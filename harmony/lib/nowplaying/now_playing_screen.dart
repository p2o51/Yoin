import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show lerpDouble;

import 'package:flutter/foundation.dart';
import 'package:flutter/gestures.dart' show PointerDeviceKind;
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart'
    show
        BoxHitTestResult,
        ContainerBoxParentData,
        ContainerRenderObjectMixin,
        OverflowBoxFit,
        RenderBoxContainerDefaultsMixin;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../app/providers.dart';
import '../data/memory/memory_store.dart';
import '../data/model/model.dart';
import '../detail/detail_routes.dart';
import '../detail/scrapbook_focus.dart';
import '../notes/note_mentions.dart' show NoteMentionLeave;
import '../playback/keep_screen_on.dart';
import '../playback/playback_context.dart';
import '../playback/playback_controller.dart';
import '../playback/playhead.dart';
import '../platform/browser/url_opener.dart';
import '../platform/storage/stores.dart';
import '../settings/settings_screen.dart' show openSettings;
import '../shell/shell_state.dart';
import '../sing/sing_controller.dart';
import '../theme/motion.dart';
import '../theme/playback_theme.dart';
import '../theme/tokens.dart';
import '../ui/adaptive/yoin_window_info.dart';
import '../ui/component/ai_service_scope.dart';
import '../ui/component/doodle/doodle.dart';
import '../ui/component/artwork_swap.dart';
import '../ui/component/explicit_badge.dart';
import '../ui/component/expressive/expressive_shapes.dart';
import '../ui/component/expressive/expressive_surface_button.dart';
import 'about_logic.dart';
import 'about_view_model.dart';
import 'about_widgets.dart';
import 'ask_bar.dart';
import 'action_glow.dart';
import 'cover_swap.dart';
import 'skip_direction.dart';
import 'devices/devices_pill.dart';
import 'devices/devices_sheet.dart';
import 'devices/devices_strings.dart';
import 'flight.dart';
import 'focus_field.dart';
import 'focus_budget.dart';
import 'focus_ink/focus_ink_drive.dart';
import 'focus_ink/focus_ink_host.dart';
import 'focus_ink/focus_ink_plans.dart';
import 'focus_ink/focus_ink_stage.dart';
import 'focus_ink/focus_ink_taps.dart';
import 'focus_ink/focus_ink_tint.dart';
import 'focus_ink/ink_idle.dart';
import 'focus_ink/focus_title_scale.dart';
import 'focus_ink/ink_shaders.dart' show InkPrograms, InkProgramsState;
import 'focus_ink/ink_text.dart' show focusActiveSize, focusShortTitleScale;
import 'focus_ink/interact.dart' show FocusLikeGate;
import 'focus_ink/solo_layout.dart';
import 'focus_ink/stage_geometry.dart' show focusSoloAboutHeight;
import 'gemini_wash.dart';
import 'haptics.dart';
import 'lyric_halftone.dart';
import 'lyric_actions.dart';
import 'lyric_idle_hint.dart';
import 'lyric_tools.dart';
import 'lyrics_logic.dart';
import 'share_sheet.dart';
import 'lyrics_view.dart';
import 'marquee.dart';
import 'now_playing_explicit_line.dart';
import 'now_playing_background.dart';
import 'now_playing_format.dart';
import 'note_compact_pane.dart';
import 'note_controller.dart';
import 'note_logic.dart';
import 'note_page.dart';
import 'note_write_bar.dart';
import 'now_playing_chrome.dart';
import 'now_playing_presentation.dart';
import 'now_playing_spine.dart';
import 'now_playing_view_model.dart';
import 'note_empty_doodle.dart';
import 'nowplaying_strings.dart';
import 'sing_scope.dart';
import 'overlay_controller.dart';
import 'play_mode_cycle.dart';
import 'playhead_clock.dart';
import 'pull_down_handoff.dart';
import '../library/add_to_playlist_flow.dart';
import '../ui/component/track_menu_sheet.dart';
import 'queue_sheet.dart';
import 'rating_and_heart.dart';
import 'scrub_cancel_mark.dart';
import 'stage_budget.dart';
import 'stage_tabs.dart';
import 'transport.dart';
import 'transport_pulse.dart';
import 'transport_signal.dart';

part 'now_playing_tabletop.dart';
part 'now_playing_two_column.dart';

double _smooth(double edge0, double edge1, double x) {
  final t = ((x - edge0) / (edge1 - edge0)).clamp(0.0, 1.0);
  return t * t * (3 - 2 * t);
}

/// The last page's index: the pager runs 0 (Lyrics) → 1 (About) → 2 (Note).
final double _lastPage = (NowPlayingDetailPage.values.length - 1).toDouble();

/// How much of [page] is on screen at pager position [p] (1 = settled on it).
double _share(double p, NowPlayingDetailPage page) => (1 - (p - page.index).abs()).clamp(0.0, 1.0);

/// [children] (one per [NowPlayingDetailPage], in order) side by side at pager
/// position [p]: each translated by its distance from [p]; off-screen pages
/// are offstage and only the nearest page takes input.
List<Widget> _pagedChildren(double p, double width, List<Widget> children) => [
  for (final (i, child) in children.indexed) _PagerPage(index: i, position: p, width: width, child: child),
];

/// The pager's move straight over the page between: from Lyrics to Notes (Write a note) and back. The two pages pass
/// as neighbours; About, which nobody asked for, doesn't sweep across the player on the way.
typedef _PageLeap = ({int from, int to});

class _PageLeapScope extends InheritedNotifier<ValueNotifier<_PageLeap?>> {
  const _PageLeapScope({required ValueNotifier<_PageLeap?> leap, required super.child}) : super(notifier: leap);

  static _PageLeap? of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<_PageLeapScope>()?.notifier?.value;
}

/// An [Animation] whose value is [map] of several parents' values (derived
/// reads for layout / paint; no status of its own).
class _Derived extends Animation<double> {
  _Derived(this.parents, this.map) : _merged = Listenable.merge(parents);

  final List<Listenable> parents;
  final Listenable _merged;
  final double Function() map;

  @override
  double get value => map();

  @override
  AnimationStatus get status => AnimationStatus.forward;

  @override
  void addListener(VoidCallback listener) => _merged.addListener(listener);

  @override
  void removeListener(VoidCallback listener) => _merged.removeListener(listener);

  @override
  void addStatusListener(AnimationStatusListener listener) {}

  @override
  void removeStatusListener(AnimationStatusListener listener) {}
}

/// An [Animation] whose value is [map] of its parent's (no rebuilds, just
/// derived reads for transitions).
class _Mapped extends Animation<double> with AnimationWithParentMixin<double> {
  _Mapped(this.parent, this.map);

  @override
  final Animation<double> parent;
  final double Function(double) map;

  @override
  double get value => map(parent.value);
}

/// The one-line window's top bar keeps this much beside its tabs: the 4 + 48 chevron, the 58 docked
/// cover slot, a 56 sliver of the context label and the 24 end padding.
const double _topBarTabsReserve = 4 + 48 + 4 + 58 + 56 + NowPlayingTokens.columnPadding;

/// Expanded top bar's docked cover (44 in a 48 slot after the 48 chevron).
const double _dockedCover = 44;
const double _dockedCoverX = 4 + 48 + 4 + 2;
const double _dockedCoverY = (NowPlayingTokens.topBarNominal - _dockedCover) / 2;

/// The Now Playing player (phone column). The column is one fixed-height
/// slot layout from [resolveStageColumnBudget]; the Expanded lyrics stage
/// interpolates every slot on the controller's detail spring by relayout
/// only (the column is not rebuilt per frame).
class NowPlayingScreen extends ConsumerStatefulWidget {
  const NowPlayingScreen({super.key, required this.controller});

  final NowPlayingOverlayController controller;

  @override
  ConsumerState<NowPlayingScreen> createState() => _NowPlayingScreenState();
}

class _NowPlayingScreenState extends ConsumerState<NowPlayingScreen> with TickerProviderStateMixin {
  final ValueNotifier<TransportKey> _pressed = ValueNotifier(TransportKey.none);

  /// The controls publish their presses, taps and lights here; the background
  /// answers them (NowPlayingTransportSignal).
  final NowPlayingTransportSignal _signal = NowPlayingTransportSignal();

  /// Focus's colour journey enters from the side the song came from, latched per song.
  String? _journeySong;
  int _journeyIndex = 0;
  bool _journeyFromRight = true;

  /// A translation was being fetched (its lines light once when it lands).
  bool _wasTranslating = false;

  /// Dark / light focus's rooms, from the cover's dark scheme and swatches.
  (Color?, List<int>)? _roomKey;
  RoomPalette? _darkRoom;
  RoomPalette? _lightRoom;
  final ValueNotifier<bool> _autoFollow = ValueNotifier(true);
  LyricFrame? _lastFrame;

  /// The lyric tools: select mode, the auto-immersive idle count, Recenter's follow flag.
  late final LyricToolsController _tools = LyricToolsController(autoFollow: _autoFollow);

  /// What the tools do (shared with the desktop shell).
  late final LyricActions _lyricActions = LyricActions(
    ref: ref,
    tools: _tools,
    context: () => context,
    mounted: () => mounted,
    notes: () => _notes.notes,
    onReveal: _revealLyrics,
    onGlow: _glowLines,
    // Select mode lives on the expanded page (the two columns are always expanded).
    onBeforeSelect: () {
      final c = widget.controller;
      if (c.stage != NowPlayingStage.expanded &&
          c.frame.presentation != NowPlayingPresentation.dualPane &&
          c.frame.presentation != NowPlayingPresentation.landscape) {
        c.expandStage();
      }
    },
  );

  /// The idle tools' slot collapsing (phone Expanded Lyrics page): 0 → 1 on the default spatial spring.
  late final SpringValue _toolsAway = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
  bool _toolsIdleEligible = false;

  /// The song's notes, the draft and delete-with-undo (one per player).
  late final NowPlayingNotes _notes = NowPlayingNotes(
    loadStore: () => ref.read(memoryStoreProvider.future),
    positionMs: () => ref.read(playheadClockProvider).shownPositionMs(),
    nowMs: () => ref.read(playbackClockProvider).wallMs(),
    seekTo: (ms) {
      // A note row: the seek's buffering is not a play/pause, and a faint band lights at the row.
      _signal
        ..recordSeek()
        ..recordLineTap();
      ref.read(nowPlayingViewModelProvider.notifier).seekTo(ms);
    },
  );

  /// The detail pager's ONE progress (0 = Lyrics, 1 = Note), shared by the
  /// Compact window, the Expanded page, the tabs and the accessory row; fed
  /// by the tabs, the horizontal swipe and the Write pill.
  late final OverlaySpring _page = OverlaySpring(vsync: this, initial: 0);

  /// A move over the page between, until the next one.
  final ValueNotifier<_PageLeap?> _leap = ValueNotifier(null);
  NowPlayingDetailPage _pageTarget = NowPlayingDetailPage.lyrics;

  /// Keyboard up over the Expanded Note page: the hero steps aside (0 → 1).
  late final SpringValue _heroYield = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);

  /// The write bar's height; the accessory slot grows with it.
  late final SpringValue _barHeight = SpringValue(
    vsync: this,
    initial: NowPlayingNoteTokens.barIdleHeight,
    spring: YoinSprings.defaultSpatial,
  );
  bool _barOpen = false;

  /// The Expanded About's accessory while the Ask bar is focused: 0 → [NowPlayingAboutTokens.askFocusedSlot].
  late final SpringValue _askSlot = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);

  /// The key hint's pink glow is up (GeminiKeyHint): at most every three days, for a few seconds.
  bool _keyHint = false;
  Timer? _keyHintTimer;
  MediaId? _scheduledTrack;
  MemoryStore? _lastStore;

  /// Between the layouts here and Focus's ink.
  late FocusInkHost _ink = _inkHost();

  FocusInkHost _inkHost() => FocusInkHost(OverlayFocusDrive(widget.controller))
    ..controlsShown = (() => 1 - _atEaseShown.value)
    ..keysFocused = _focusIdle.holdAwake
    ..formatShown.value = widget.controller.stage != NowPlayingStage.immersive;

  /// Whether Focus lays out round timed lines, and how far it is there.
  final FocusLyricsLaid _lyricsLaid = FocusLyricsLaid();
  late final SpringValue _linePresence = SpringValue(
    vsync: this,
    initial: 1,
    spring: YoinSprings.of(MotionTokens.stageSettle),
  );

  final FocusLikeGate _likeGate = FocusLikeGate();

  /// The format tags beside the artist: shown a moment, once each time the player opens.
  Timer? _formatTimer;
  bool _wasOpen = false;
  String? _formatSong;
  static const Duration _formatTime = Duration(seconds: 4);

  /// Focus at ease: the idle count and its shown progress (Standard slow spatial).
  final FocusIdleCount _focusIdle = FocusIdleCount();
  final FocusEntryIdle _entryIdle = FocusEntryIdle();
  bool _screenReader = false;
  late final SpringValue _atEase = SpringValue(
    vsync: this,
    initial: 0,
    spring: YoinSprings.of(MotionTokens.standardSlowSpatial),
  );
  bool _idleEligible = false;

  /// At ease as shown: capped by the focus itself and gone in Expanded, so
  /// leaving focus unwinds it on the focus's own clock.
  late Animation<double> _atEaseShown = _easeShown();

  Animation<double> _easeShown() => _Derived(
    [_atEase.animation, _ink.pose, widget.controller.detail.animation],
    () =>
        focusIdleAmount(_atEase.value, _ink.pose.value) * (1 - widget.controller.detail.value.clamp(0.0, 1.0)),
  );

  @override
  void initState() {
    super.initState();
    widget.controller.addListener(_onStage);
    _focusIdle.shownAlpha = () => focusKeysAlpha(_atEaseShown.value);
    _lyricsLaid.addListener(_onLyricsLaid);
    InkPrograms.instance.state.addListener(_onInk);
    _onFormat();
    widget.controller.handleComposerBack = _innerBack;
    widget.controller.detail.animation.addListener(_gateFocus);
    widget.controller.full.animation.addListener(_onFull);
    _page.animation.addListener(_gateFocus);
    _notes.addListener(_onNotes);
    _focusIdle.addListener(_onIdle);
    _tools.addListener(_onTools);
    _tools.idle.addListener(_onToolsIdle);
    _lyricActions.addListener(_onTools);
    _autoFollow.addListener(_onTools);
    _notes
      ..onSaved = _glowSaveNote
      ..onDeleted = _glowDeleteNote;
  }

  /// A note saved: ink rises from the Write pill (or the lyrics' foot) to the current line; not for a note
  /// that landed on the previous song (the song moved on while it was being written).
  void _glowSaveNote(MediaId target) {
    if (!shouldGlowNoteSave(target, _notes.current?.trackId)) return;
    final area = _signal.lyricsAreaRoot;
    final from =
        _signal.anchorOf(GlowAnchor.write) ??
        (area == null ? null : Rect.fromCircle(center: Offset(area.center.dx, area.bottom), radius: 1));
    _signal.glow(ActionGlowKind.noteSave, from, targetY: _signal.currentLineRootY ?? double.nan);
  }

  /// A note deleted: its line's light shrinks back.
  void _glowDeleteNote() => _signal.glow(
    ActionGlowKind.noteDelete,
    _signal.lyricsAreaRoot ?? _signal.anchorOf(GlowAnchor.write),
    targetY: _signal.currentLineRootY ?? double.nan,
  );

  /// New lines arrived (a search result, the editor, a translation): each lights once, top to bottom.
  void _revealLyrics() => WidgetsBinding.instance.addPostFrameCallback((_) {
    if (mounted) _signal.glow(ActionGlowKind.lyricsReveal, null, areaRoot: _signal.lyricsAreaRoot);
  });

  /// Copied or shared lyrics: a band over the current line.
  void _glowLines() =>
      _signal.glow(ActionGlowKind.lineGlow, _signal.lyricsAreaRoot, targetY: _signal.currentLineRootY ?? double.nan);

  /// The room's colours for focus: the cover's DARK scheme (whatever the
  /// theme) seeds both rooms, its other hues off the cover's swatches.
  void _syncRooms(Color? seed, CoverField? field) {
    final key = (seed, field?.swatches ?? const <int>[]);
    if (_roomKey != null && _roomKey!.$1 == key.$1 && listEquals(_roomKey!.$2, key.$2)) return;
    _roomKey = key;
    final dark = playbackThemeData(seed, Brightness.dark).colorScheme;
    final p = dark.primary.toARGB32(), sc = dark.secondary.toARGB32(), t = dark.tertiary.toARGB32();
    _darkRoom = darkRoomOf(p, sc, t, key.$2);
    _lightRoom = lightRoomOf(p, sc, t, key.$2);
  }

  /// The journey's side for the song now on screen: a step back in the queue
  /// enters from the left, anything else from the right.
  void _syncJourney(NowPlayingUiState state) {
    if (state is! NowPlayingContent) return;
    if (state.songKey == _journeySong) {
      _journeyIndex = state.currentIndex;
      return;
    }
    if (_journeySong != null) _journeyFromRight = lyricFlowForward(_journeyIndex, state.currentIndex);
    _journeySong = state.songKey;
    _journeyIndex = state.currentIndex;
  }

  /// A translation: the slow sweep while it is fetched, each line lights once when it lands.
  void _syncTranslating(NowPlayingUiState state) {
    final translating = state is NowPlayingContent && state.translating;
    final shown = state is NowPlayingContent && state.showTranslation;
    if (translating == _wasTranslating) return;
    final landed = _wasTranslating && !translating && shown;
    _wasTranslating = translating;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _signal.lyricsWaiting.value = translating;
      if (landed) _revealLyrics();
    });
  }

  /// Select mode changed (the pager stops swiping, the tools stay) or the
  /// follow flag did (it gates the auto-hide).
  /// The ink's shaders are here, or there are none: what Focus offers follows. (That they started loading, said while
  /// the stage is first built, changes nothing here.)
  void _onInk() {
    if (InkPrograms.instance.state.value != InkProgramsState.loading) _onTools();
  }

  void _onTools() {
    if (mounted) setState(() {});
  }

  /// The phone's Expanded Lyrics page: idle tools collapse their slot (the
  /// title sinks to where their bottom edge was, the lyrics grow).
  void _onToolsIdle() {
    if (!mounted) return;
    final target = _tools.idle.idle ? 1.0 : 0.0;
    if (_reduced) {
      _toolsAway.snapTo(target);
    } else {
      _toolsAway.animateTo(target);
    }
  }

  /// The tools step away only while synced lyrics play and follow on the
  /// Lyrics page with the tools on screen, and not while picking lines.
  void _trackToolsIdle(NowPlayingUiState state, {required bool singEnabled}) {
    final lyricsPage = _pageTarget == NowPlayingDetailPage.lyrics;
    final eligible = lyricToolsIdleEligible(
      isPlaying: state is NowPlayingContent && state.isPlaying,
      hasSyncedLyrics:
          state is NowPlayingContent && state.lyrics is LyricsReady && (state.lyrics as LyricsReady).sheet.isSynced,
      autoScroll: _autoFollow.value,
      lyricsPageSelected: lyricsPage,
      toolsOnScreen: _toolsOnStage,
      selectingLines: _tools.selection.active,
      singEnabled: singEnabled,
      screenReader: MediaQuery.accessibleNavigationOf(context),
    );
    if (eligible == _toolsIdleEligible) return;
    _toolsIdleEligible = eligible;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _tools.idle.track(_toolsIdleEligible);
    });
  }

  /// Select mode lives on the Lyrics page of its song: it ends with a song
  /// change, a lyrics swap, or the page leaving the screen.
  void _syncSelection(NowPlayingUiState state) {
    _lyricActions.syncSelection(state, onScreen: _pageTarget == NowPlayingDetailPage.lyrics && _toolsOnStage);
  }

  /// The stage shows the page's tools: always in two columns (out of Focus), elsewhere once it is Expanded.
  bool get _toolsOnStage => switch (widget.controller.frame.presentation) {
    NowPlayingPresentation.dualPane ||
    NowPlayingPresentation.landscape => widget.controller.stage != NowPlayingStage.immersive,
    _ => widget.controller.stage == NowPlayingStage.expanded,
  };

  /// Sing turned on from the cover's menu: its level is in the lyric keys.
  void _openLyrics() {
    _selectPage(NowPlayingDetailPage.lyrics);
    // In landscape they are beside the cover already.
    if (widget.controller.presentation != NowPlayingPresentation.landscape) widget.controller.expandStage();
  }

  /// The player's inner back levels the overlay controller asks first: the
  /// composer, then select mode (system back leaves select mode first).
  bool _innerBack() => _closeComposer() || _tools.handleBack();

  void _onIdle() {
    if (!mounted) return;
    final target = _focusIdle.idle ? 1.0 : 0.0;
    if (_reduced) {
      _atEase.snapTo(target);
    } else {
      _atEase.animateTo(target);
    }
  }

  /// The controls step away while the song plays in Focus, and at once with the way in; never while a screen
  /// reader runs (it sends no taps to bring them back).
  void _trackIdle(NowPlayingUiState state) {
    final inFocus = widget.controller.stage == NowPlayingStage.immersive;
    _entryIdle.focusChanged(inFocus, _nowMs());
    final synced = _synced(state);
    final eligible = focusIdleEligible(
      immersive: inFocus,
      playing: state is NowPlayingContent && state.isPlaying,
      selecting: false,
      hasSyncedLyrics: synced,
      keepsLyrics: true,
    );
    final screenReader = MediaQuery.accessibleNavigationOf(context);
    if (eligible == _idleEligible && screenReader == _screenReader) return;
    _idleEligible = eligible;
    _screenReader = screenReader;
    final first = _entryIdle.firstIdleMs(_nowMs());
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _focusIdle.track(eligible: _idleEligible, idleMs: _screenReader ? null : focusIdleMs, firstIdleMs: first);
    });
  }

  int _nowMs() => ref.read(playbackClockProvider).wallMs();

  bool _synced(NowPlayingUiState state) =>
      state is NowPlayingContent && state.lyrics is LyricsReady && (state.lyrics as LyricsReady).sheet.isSynced;

  /// Focus with or without lyrics, told after the frame that shows them.
  void _syncLyricsLaid(NowPlayingUiState state) {
    if (state is! NowPlayingContent) return;
    final lines = _synced(state);
    final loading = state.lyrics is LyricsLoading;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _lyricsLaid.update(songId: state.songKey, hasLines: lines, loading: loading);
    });
  }

  void _onLyricsLaid() {
    if (!mounted) return;
    if (_reduced || _ink.stage.value <= 0) {
      _linePresence.snapTo(_lyricsLaid.target);
    } else {
      _linePresence.animateTo(_lyricsLaid.target);
    }
  }

  /// The format tags: up as the player opens, for a few seconds; a new song or Focus ends them.
  void _onFormat() {
    final c = widget.controller;
    final open = c.expanded;
    if (open && !_wasOpen) {
      _formatSong = null;
      final shown = c.stage != NowPlayingStage.immersive;
      _ink.formatShown.value = shown;
      _formatTimer?.cancel();
      if (shown) _formatTimer = Timer(_formatTime, _endFormat);
    } else if (c.stage == NowPlayingStage.immersive) {
      _endFormat();
    }
    _wasOpen = open;
  }

  void _endFormat() {
    _formatTimer?.cancel();
    _formatTimer = null;
    if (mounted) _ink.formatShown.value = false;
  }

  void _syncFormat(NowPlayingUiState state) {
    if (state is! NowPlayingContent || state.songKey == _formatSong) return;
    final before = _formatSong;
    _formatSong = state.songKey;
    if (before != null) WidgetsBinding.instance.addPostFrameCallback((_) => _endFormat());
  }

  /// The body tells the controller whether its cover can focus; a stale
  /// Immersive drops back to rest after this frame.
  void _offerFocus(bool offered) {
    final c = widget.controller;
    c.focusOffered = offered;
    if (!offered && c.stage == NowPlayingStage.immersive) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) c.dropFocusIfUnoffered();
      });
    }
  }

  @override
  void didUpdateWidget(NowPlayingScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.controller != widget.controller) {
      oldWidget.controller.removeListener(_onStage);
      if (oldWidget.controller.handleComposerBack == _innerBack) oldWidget.controller.handleComposerBack = null;
      oldWidget.controller.detail.animation.removeListener(_gateFocus);
      widget.controller.addListener(_onStage);
      final ink = _ink;
      _ink = _inkHost();
      _atEaseShown = _easeShown();
      WidgetsBinding.instance.addPostFrameCallback((_) => ink.dispose());
      widget.controller.handleComposerBack = _innerBack;
      widget.controller.detail.animation.addListener(_gateFocus);
    }
  }

  @override
  void dispose() {
    widget.controller.removeListener(_onStage);
    if (widget.controller.handleComposerBack == _innerBack) widget.controller.handleComposerBack = null;
    widget.controller.detail.animation.removeListener(_gateFocus);
    widget.controller.full.animation.removeListener(_onFull);
    _tools.removeListener(_onTools);
    _tools.idle.removeListener(_onToolsIdle);
    _autoFollow.removeListener(_onTools);
    _lyricActions.dispose();
    _tools.dispose();
    _toolsAway.dispose();
    _notes.removeListener(_onNotes);
    _notes.dispose();
    _page.dispose();
    _leap.dispose();
    _askSlot.dispose();
    _keyHintTimer?.cancel();
    _heroYield.dispose();
    _barHeight.dispose();
    _focusIdle
      ..removeListener(_onIdle)
      ..dispose();
    InkPrograms.instance.state.removeListener(_onInk);
    _formatTimer?.cancel();
    _lyricsLaid.dispose();
    _linePresence.dispose();
    _atEase.dispose();
    _ink.dispose();
    _pressed.dispose();
    _autoFollow.dispose();
    _signal.dispose();
    super.dispose();
  }

  bool get _reduced => MediaQuery.disableAnimationsOf(context);

  /// Back while writing puts the pen down and nothing else (the draft
  /// stays): the composer is its own back level, before the stage and
  /// Full → panel (QA r2_37).
  bool _closeComposer() {
    if (!_notes.focused && !_notes.pendingFocus) return false;
    _notes.cancelPendingFocus();
    _notes.focus.unfocus();
    return true;
  }

  /// Back to Compact (or the player closing) ends the writing; entering Expanded
  /// resets lyric auto-follow even when a rapid re-entry skipped unmounting _LyricsList.
  /// A double tap on Focus's cover: it only ever likes.
  void _likeFromCover(NowPlayingContent state) {
    YoinHaptics.click();
    if (_likeGate.shouldLike(state.songKey, starred: state.isStarred, nowMs: _nowMs())) {
      unawaited(Future.sync(ref.read(nowPlayingViewModelProvider.notifier).toggleFavorite));
    }
  }

  void _onStage() {
    _onFormat();
    if (widget.controller.stage == NowPlayingStage.expanded) {
      if (!_autoFollow.value) _autoFollow.value = true;
    } else if (_notes.focused) {
      _notes.focus.unfocus();
    }
  }

  /// The Write pill's keyboard waits for the page to land: the stage (nearly)
  /// expanded and the pager settled on Note.
  void _gateFocus() {
    if (!_notes.pendingFocus) return;
    if (widget.controller.detail.value >= noteWriteFocusStageProgress &&
        _pageTarget == NowPlayingDetailPage.note &&
        (_page.value - NowPlayingDetailPage.note.index).abs() < 0.02) {
      _notes.takePendingFocus();
    }
  }

  void _onNotes() {
    if (_notes.open != _barOpen && mounted) setState(() => _barOpen = _notes.open);
  }

  void _selectPage(NowPlayingDetailPage page, {double velocity = 0}) {
    if (page != _pageTarget) {
      // Leaving the Note page puts the pen down; leaving About folds the Ask bar.
      if (page != NowPlayingDetailPage.note && _notes.focused) _notes.focus.unfocus();
      if (page != NowPlayingDetailPage.about) ref.read(nowPlayingAboutProvider.notifier).onAskCollapse();
      // Returning to Lyrics from About / Note resumes following the playhead (Android #263).
      if (page == NowPlayingDetailPage.lyrics && !_autoFollow.value) _autoFollow.value = true;
      setState(() => _pageTarget = page);
    }
    // Landing on About asks for the song's About once (nothing when it is cached).
    if (page == NowPlayingDetailPage.about) ref.read(nowPlayingAboutProvider.notifier).onAboutOpened();
    final target = page.index.toDouble();
    final leap = _leap.value;
    if (leap == null || (page.index != leap.from && page.index != leap.to)) {
      // Only from a page at rest: from between two, both are on screen and the move carries on from there.
      final from = _page.value.round();
      final resting = (_page.value - from).abs() < 0.02;
      _leap.value = resting && (page.index - from).abs() > 1 ? (from: from, to: page.index) : null;
    }
    if (_reduced) {
      _page.snapTo(target);
    } else {
      _page.animateTo(target, YoinSprings.defaultSpatial, velocity: velocity);
    }
  }

  void _onPageDrag(double dx, double width) {
    if (width <= 0) return;
    _leap.value = null;
    _page.snapTo((_page.value - dx / width).clamp(0.0, _lastPage));
  }

  void _onPageDragEnd(double velocityPx, double width) {
    final v = width <= 0 ? 0.0 : -velocityPx / width;
    final p = _page.value;
    // A fling moves one page from where the finger left it; a slow release settles on the nearest.
    final settled = v.abs() > 0.4 ? (v > 0 ? p.floor() + 1 : p.ceil() - 1) : p.round();
    _selectPage(NowPlayingDetailPage.values[settled.clamp(0, _lastPage.toInt())], velocity: v);
  }

  /// The Write pill: the Note page, expanded, the keyboard once it has landed.
  void _write() {
    _notes.requestWriting();
    _selectPage(NowPlayingDetailPage.note);
    widget.controller.expandStage();
    _gateFocus();
  }

  void _onBarHeight(double height) {
    if (!mounted) return;
    if (_reduced) {
      _barHeight.snapTo(height);
    } else {
      _barHeight.animateTo(height);
    }
  }

  /// The song on stage feeds the notes after the frame (not during build).
  void _syncNotes(NowPlayingUiState state) {
    final track = state is NowPlayingContent ? state.track : null;
    if (track?.id == _scheduledTrack && _notes.current?.title == (track?.title ?? '')) return;
    _scheduledTrack = track?.id;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _notes.setCurrent(track == null ? null : NoteTarget.of(track));
    });
  }

  AboutUiState? _lastAbout;

  /// About says the AI key is missing: the soft pink glow, at most every three
  /// days, held a few seconds then let fade (GeminiKeyHint).
  void _trackKeyHint(AboutUiState about) {
    final missing = about is AboutKeyMissing;
    final was = _lastAbout is AboutKeyMissing;
    _lastAbout = about;
    if (!missing || was) return;
    final KeyValueStore store;
    try {
      store = ref.read(keyValueStoreProvider);
    } catch (_) {
      return;
    }
    final now = ref.read(playbackClockProvider).wallMs();
    unawaited(
      AiKeyHint.claim(store, now).then((claimed) {
        if (!claimed || !mounted) return;
        setState(() => _keyHint = true);
        _keyHintTimer?.cancel();
        _keyHintTimer = Timer(AiKeyHint.hold, () {
          if (mounted) setState(() => _keyHint = false);
        });
      }, onError: (Object _) {}),
    );
  }

  StageMetrics _metrics(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final scaler = MediaQuery.textScalerOf(context);
    double line(TextStyle s, {double sizeFactor = 1}) =>
        scaler.scale(s.fontSize! * sizeFactor) * (s.height ?? 1.25) / sizeFactor;
    return StageMetrics(
      heroArtistLine: line(text.titleMedium!),
      heroTitleLine: line(text.displaySmall!),
      activeLyricLine: line(text.bodyLarge!),
      inactiveLyricLine: line(text.bodyMedium!),
      timeLabelLine: line(text.labelLarge!),
    );
  }

  /// The enlarged phone's spec, or null for the phone column. On Medium the
  /// panel ⇄ Full container keeps ONE body: it is the enlarged phone as soon
  /// as the container leaves the panel, its rating column growing with the
  /// container so the change never pops (NowPlayingOverlayHost).
  NowPlayingEnlargedSpec? _enlargedSpec() {
    final c = widget.controller;
    final frame = c.frame;
    final f = frame.panelFamily ? c.full.value.clamp(0.0, 1.0) : 1.0;
    final enlargedBody = switch (frame.presentation) {
      NowPlayingPresentation.enlarged => true,
      NowPlayingPresentation.panel => frame.panelFamily && c.window.layoutMode == LayoutMode.medium && f > 0,
      _ => false,
    };
    if (!enlargedBody) return null;
    final spec = nowPlayingEnlargedSpec(frame.windowWidth);
    return NowPlayingEnlargedSpec(
      columnWidth: spec.columnWidth,
      // 56 everywhere, the enlarged column too (owner 2026-11-27).
      ratingColumn: NowPlayingChrome.ratingColumn,
      controlSize: f > 0.5 ? spec.controlSize : NowPlayingTokens.controlSize,
    );
  }

  /// Medium's panel ⇄ Full grows the enlarged spec with the container:
  /// rebuild per frame only while that container moves.
  void _onFull() {
    final c = widget.controller;
    if (!mounted || !c.frame.panelFamily) return;
    if (c.window.layoutMode == LayoutMode.medium) {
      setState(() {});
    } else if (_dualBody() != _lastDual) {
      // Wide swaps bodies at the container spring's midpoint: the two
      // columns are never laid out at panel width, the phone column never
      // stretched across the window.
      setState(() {});
    }
  }

  bool _lastDual = false;

  /// The two-column body shows (Wide Full; past the container's midpoint).
  bool _dualBody() {
    final c = widget.controller;
    if (c.frame.presentation != NowPlayingPresentation.dualPane) return false;
    return !c.frame.panelFamily || c.full.value > 0.5;
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(nowPlayingViewModelProvider);
    _syncNotes(state);
    _trackIdle(state);
    _syncLyricsLaid(state);
    _syncFormat(state);
    _syncSelection(state);
    final singing = ref.watch(singControllerProvider.select((s) => s.shown && s.enabled));
    _trackToolsIdle(state, singEnabled: singing);
    _tools.actions = _lyricActions.actionsFor(state);
    ref.listen(memoryStoreProvider, (_, next) {
      final store = next.value;
      if (!next.hasValue || identical(store, _lastStore)) return;
      final hadStore = _lastStore != null;
      _lastStore = store;
      if (hadStore) _notes.accountChanged();
    });
    // Keep screen on switched on (the cover's song sheet): the room brightens for a moment.
    ref.listen(keepScreenOnPreferenceProvider, (was, on) {
      if (on && was == false) _signal.glow(ActionGlowKind.roomLift, null);
    });
    final field = ref.watch(playbackThemeProvider.select((t) => t.field));
    _syncRooms(ref.watch(playbackThemeProvider.select((t) => t.seed)), field);
    _syncJourney(state);
    _syncTranslating(state);
    final colors = Theme.of(context).colorScheme;
    final padding = MediaQuery.paddingOf(context);
    final insets = EdgeInsets.fromLTRB(
      padding.left,
      padding.top,
      padding.right,
      math.max(padding.bottom, NowPlayingTokens.columnBottomFloor),
    );
    final strings = NowPlayingStrings.of(context);
    // Rebuild on stage changes (the keyboard lift only applies to Expanded).
    NowPlayingOverlayScope.maybeOf(context);
    final expanded = widget.controller.stage == NowPlayingStage.expanded;
    final noteStage = expanded && _pageTarget == NowPlayingDetailPage.note;
    final about = ref.watch(nowPlayingAboutProvider);
    // About stays lazy (asked for once the page is shown), but "shown" includes
    // staying on it while the song changes: only a page select asked, so the
    // next song sat on "Load song info" (Android 11-16). The previous song's
    // fetch is dropped by the song change itself.
    ref.listen(nowPlayingAboutProvider.select((a) => a.song), (previous, song) {
      if (song == null || song == previous || _pageTarget != NowPlayingDetailPage.about) return;
      scheduleMicrotask(() {
        if (mounted && _pageTarget == NowPlayingDetailPage.about) {
          ref.read(nowPlayingAboutProvider.notifier).onAboutOpened();
        }
      });
    });
    _trackKeyHint(about.about);
    final askFocused = about.ask is AskFocused;
    // The Ask bar grows the Expanded About's accessory while focused.
    if (_reduced) {
      _askSlot.snapTo(askFocused ? NowPlayingAboutTokens.askFocusedSlot : 0);
    } else {
      _askSlot.animateTo(askFocused ? NowPlayingAboutTokens.askFocusedSlot : 0);
    }
    final askStage = expanded && _pageTarget == NowPlayingDetailPage.about && askFocused;
    // The keyboard over the Expanded Note page (or the focused Ask bar): the
    // column ends on it (the nav bar's share already cleared by [insets]).
    final imeLift = noteStage || askStage
        ? math.max(0.0, MediaQuery.viewInsetsOf(context).bottom - insets.bottom)
        : 0.0;
    final yieldHero = ((noteStage && _barOpen) || askStage) && imeLift > 0;
    if (_reduced) {
      _heroYield.snapTo(yieldHero ? 1 : 0);
    } else {
      _heroYield.animateTo(yieldHero ? 1 : 0);
    }
    final content = state is NowPlayingContent ? state : null;
    final pulseKey = content == null
        ? null
        : TransportPulseKey(songId: content.songKey, isPlaying: content.isPlaying, queueIndex: content.currentIndex);
    final player = LyricToolsScope(
      controller: _tools,
      // Any touch on the player re-arms the tools' idle count (lyricToolsTouchTracker)
      // and tells the background where the finger went down, for a tapped
      // line's band (the room sits under the content and never sees the press).
      child: Listener(
        behavior: HitTestBehavior.translucent,
        onPointerDown: (e) {
          _tools.idle.onInteraction();
          _signal.recordPointerDown(e.position);
          _focusIdle.onInteraction();
        },
        onPointerMove: (_) => _focusIdle.onInteraction(),
        // (a mouse's: the engine makes one up before a finger that lands, and a first tap only wakes)
        onPointerHover: (e) {
          if (e.kind != PointerDeviceKind.touch) _focusIdle.onInteraction();
        },
        child: FocusInkScope(
          host: _ink,
          child: ColoredBox(
            color: colors.surface,
            child: Stack(
              fit: StackFit.expand,
              children: [
                NowPlayingBackground(
                  field: field,
                  // The ink has no use for the old colour field: it stands in only where there is no ink.
                  focus: _ink.fieldOf,
                  signal: _signal,
                  pulseKey: pulseKey,
                  isPlaying: content?.isPlaying ?? false,
                  songProgress: () => ref.read(playheadClockProvider).progress(),
                  journeyFromRight: _journeyFromRight,
                  darkRoom: _darkRoom,
                  lightRoom: _lightRoom,
                  // The current lyric line is drawn in primary.
                  lyricColor: colors.primary,
                ),
                // The AI thinking (a question, About's first fetch), or the key hint's glow.
                GeminiWash(thinking: about.thinking, keyHint: _keyHint),
                FocusInkStage(
                  host: _ink,
                  signal: _signal,
                  state: content,
                  clock: ref.watch(playheadClockProvider),
                  direction: _journeyFromRight ? 1 : -1,
                  atEase: _atEaseShown,
                  linePresence: _linePresence.animation,
                ),
                // Into / out of the hinge layout: the posture swap (fade + scale).
                // Keyed on the posture alone: a song arriving is not a posture swap.
                NowPlayingPostureSwap(
                  tabletop: widget.controller.frame.presentation == NowPlayingPresentation.tabletop,
                  child: switch (state) {
                    // Nothing playing. The shell no longer opens the player onto this (the pill goes to
                    // Library instead, owner 2026-12-02); it can still show if playback is cleared while
                    // the player is open: the Note page's wave landing as a note, over the line.
                    NowPlayingIdle() => _IdleContent(label: strings.emptyNothingPlaying),
                    NowPlayingContent() when widget.controller.frame.presentation == NowPlayingPresentation.tabletop =>
                      _HingePane(
                        state: state,
                        controller: widget.controller,
                        insets: padding,
                        pressed: _pressed,
                        autoFollow: _autoFollow,
                        notes: _notes,
                        page: _page.animation,
                        pageTarget: _pageTarget,
                        onSelectPage: _selectPage,
                        onPageDrag: _onPageDrag,
                        onPageDragEnd: _onPageDragEnd,
                        onWrite: _write,
                        onBarHeight: _onBarHeight,
                        barHeight: _barHeight.animation,
                        askSlot: _askSlot.animation,
                        onOfferFocus: _offerFocus,
                      ),
                    NowPlayingContent() when widget.controller.frame.presentation == NowPlayingPresentation.landscape =>
                      _DensePane(
                        state: state,
                        controller: widget.controller,
                        insets: padding,
                        pressed: _pressed,
                        autoFollow: _autoFollow,
                        notes: _notes,
                        page: _page.animation,
                        pageTarget: _pageTarget,
                        onSelectPage: _selectPage,
                        onPageDrag: _onPageDrag,
                        onPageDragEnd: _onPageDragEnd,
                        onBarHeight: _onBarHeight,
                        barHeight: _barHeight.animation,
                        askSlot: _askSlot.animation,
                        linePresence: _linePresence.animation,
                        atEase: _atEaseShown,
                        onOfferFocus: _offerFocus,
                      ),
                    NowPlayingContent() when (_lastDual = _dualBody()) => _DualPane(
                      state: state,
                      controller: widget.controller,
                      insets: insets,
                      metrics: _metrics(context),
                      pressed: _pressed,
                      autoFollow: _autoFollow,
                      notes: _notes,
                      page: _page.animation,
                      pageTarget: _pageTarget,
                      onSelectPage: _selectPage,
                      onPageDrag: _onPageDrag,
                      onPageDragEnd: _onPageDragEnd,
                      onWrite: _write,
                      onBarHeight: _onBarHeight,
                      barHeight: _barHeight.animation,
                      askSlot: _askSlot.animation,
                      linePresence: _linePresence.animation,
                      atEase: _atEaseShown,
                      onOfferFocus: _offerFocus,
                    ),
                    NowPlayingContent() => Padding(
                      padding: insets,
                      child: LayoutBuilder(
                        builder: (context, constraints) {
                          final budget = resolveStageColumnBudget(
                            width: constraints.maxWidth,
                            height: constraints.maxHeight,
                            metrics: _metrics(context),
                            devicePixelRatio: MediaQuery.devicePixelRatioOf(context),
                            previousFrame: _lastFrame,
                            enlarged: _enlargedSpec(),
                          );
                          _lastFrame = budget.lyricFrame;
                          final focus = resolveStageFocus(
                            rest: budget,
                            metrics: _metrics(context),
                            devicePixelRatio: MediaQuery.devicePixelRatioOf(context),
                            enlarged: _enlargedSpec(),
                            ink: InkPrograms.instance.programs != null,
                          );
                          final spread = focusColumnSpread(
                            size: constraints.biggest,
                            focus: focus,
                            enlarged: _enlargedSpec(),
                          );
                          _offerFocus(focus != null);
                          if (content != null && focus != null) {
                            final text = Theme.of(context).textTheme;
                            _ink.plan = focusColumnPlan(
                              size: constraints.biggest,
                              insets: insets,
                              rest: budget,
                              focus: focus,
                              spread: spread,
                              titleInk: measureFocusTitleInk(
                                context,
                                title: content.track.title ?? '',
                                titleStyle: text.displaySmall!,
                                artist: content.track.artist ?? '',
                                artistStyle: text.titleMedium!,
                                beside: budget.heroOneLine,
                                gap: NowPlayingTokens.heroOneLineGap,
                              ),
                            );
                          }
                          // The enlarged phone narrows to its cover row, centred (the
                          // stage lays its column out in the middle of the width).
                          return _Stage(
                            budget: budget,
                            focus: focus,
                            spread: spread,
                            atEase: _atEaseShown,
                            state: state,
                            controller: widget.controller,
                            pressed: _pressed,
                            autoFollow: _autoFollow,
                            windowTop: insets.top,
                            notes: _notes,
                            page: _page.animation,
                            pageTarget: _pageTarget,
                            onSelectPage: _selectPage,
                            onPageDrag: _onPageDrag,
                            onPageDragEnd: _onPageDragEnd,
                            onWrite: _write,
                            heroYield: _heroYield.animation,
                            barHeight: _barHeight.animation,
                            askSlot: _askSlot.animation,
                            onBarHeight: _onBarHeight,
                            imeLift: imeLift,
                            toolsAway: _toolsAway.animation,
                          );
                        },
                      ),
                    ),
                  },
                ),
                if (content != null)
                  FocusInkTaps(
                    host: _ink,
                    hidden: () => _focusIdle.hidden,
                    onCoverTap: widget.controller.toggleFocus,
                    onCoverMenu: (context) => _coverMenu(context, widget.controller, content.track),
                    onLike: content.canFavorite ? () => _likeFromCover(content) : null,
                    onSeek: (ms) {
                      _signal.recordSeek();
                      ref.read(nowPlayingViewModelProvider.notifier).seekTo(ms);
                      _focusIdle.onPassingTap();
                    },
                  ),
                // The wave bar drag's return mark: over everything, so no row clips it (YOI-70).
                Positioned.fill(child: ScrubCancelMark(signal: _signal)),
              ],
            ),
          ),
        ),
      ),
    );
    final screen = SingHost(
      lyricKeys: _pageTarget == NowPlayingDetailPage.lyrics && _toolsOnStage && !_tools.selection.active,
      openLyrics: _openLyrics,
      child: player,
    );
    return NoteMentionLeave(
      // A note's mention opens its page the way Go to album does: the player closes first.
      leave: (open) => _leaveTo(widget.controller, open),
      child: NowPlayingShareScope(
        open: _lyricActions.openShare,
        child: NowPlayingSignalScope(
          signal: _signal,
          child: _PageLeapScope(leap: _leap, child: screen),
        ),
      ),
    );
  }
}

enum _Slot { topBar, cover, rating, spine, tabs, lyricsWindow, lyricsFocus, lyricsFull, controls, hero, accessory }

class _StageDelegate extends MultiChildLayoutDelegate {
  _StageDelegate({
    required this.budget,
    required this.focusPose,
    required this.detail,
    required this.focus,
    required this.atEase,
    required this.page,
    required this.heroYield,
    required this.barHeight,
    required this.askSlot,
    required this.imeLift,
    required this.toolsCollapse,
    required this.ink,
    required this.spread,
  }) : super(relayout: Listenable.merge([ink.stage, detail, focus, atEase, page, heroYield, barHeight, askSlot, toolsCollapse]));

  final StageColumnBudget budget;

  /// Focus's ink, and how much wider than the column its title is set, each side (a near-square window).
  final FocusInkHost ink;
  final double spread;

  /// The focus pose (null: the cover is a plain image).
  final StageFocusPose? focusPose;
  final Animation<double> detail;
  final Animation<double> focus;

  /// Focus at ease as shown: the transport's first row steps away and the
  /// focus lyrics run on into its place.
  final Animation<double> atEase;

  /// The pager (0 Lyrics → 1 About → 2 Note): the write bar's extra height is
  /// the Note page's, the focused Ask bar's the About page's.
  final Animation<double> page;

  /// The hero stepping aside for the keyboard (0 → 1).
  final Animation<double> heroYield;
  final Animation<double> barHeight;

  /// The focused Ask bar's accessory (0 at rest).
  final Animation<double> askSlot;

  /// The keyboard's height over the column's bottom inset (Expanded Note / a focused Ask bar only).
  final double imeLift;

  /// The Expanded Lyrics page's tools slot closing (0 → 1): idle tools. The
  /// title sinks onto it and the lyrics grow.
  final Animation<double> toolsCollapse;

  @override
  void performLayout(Size size) {
    final d = detail.value.clamp(0.0, 1.0);
    final fp = focusPose;
    final f = fp == null ? 0.0 : focus.value.clamp(0.0, 1.0);
    final p = page.value.clamp(0.0, _lastPage);
    final lyricsShare = _share(p, NowPlayingDetailPage.lyrics);
    final aboutShare = _share(p, NowPlayingDetailPage.about);
    final noteShare = _share(p, NowPlayingDetailPage.note);
    final y = heroYield.value.clamp(0.0, 1.0);
    final s = stageSlotsAt(budget, fp, f: f, d: d);
    final full = StageSlots.lerp(budget, 1);
    // The column: centred, narrowing to the focus cover.
    final live = liveStageWidth(budget, fp, f: f, d: d);
    final x0 = (size.width - live) / 2;
    final restX = (size.width - budget.stageWidth) / 2;
    final w = live;
    // The open write bar grows the accessory slot (Expanded, Note page).
    final bar = barHeight.value + NowPlayingNoteTokens.barTopGap;
    final ask = askSlot.value;
    final barExtra = d * (noteShare * math.max(0.0, bar - s.accessory) + aboutShare * math.max(0.0, ask - s.accessory));
    final fullBarExtra =
        noteShare * math.max(0.0, bar - full.accessory) + aboutShare * math.max(0.0, ask - full.accessory);
    final heroH = s.hero * (1 - y);
    final collapse = toolsCollapse.value.clamp(0.0, 1.0) * lyricsShare;
    final accessoryH = math.max(0.0, s.accessory + barExtra - d * collapse * LyricToolsMetrics.expandedAccessory);

    // The top bar keeps its 48 row; as it retreats over a shorter slot it
    // rides up with the slot's bottom edge.
    final barH = math.max(s.topBar, NowPlayingTokens.topBarMin);
    layoutChild(_Slot.topBar, BoxConstraints.tight(Size(w, barH)));
    positionChild(_Slot.topBar, Offset(x0, s.topBar - barH));

    // The cover grows (focus) or flies to the docked slot (Expanded); it only moves and scales.
    final g = _smooth(0, 1, d);
    final baseCover = fp == null ? budget.cover : lerpDouble(budget.cover, fp.cover, f)!;
    final coverSize = lerpDouble(baseCover, _dockedCover, g)!;
    if (hasChild(_Slot.cover)) {
      final baseX = fp == null
          ? restX + NowPlayingTokens.columnPadding
          : lerpDouble(restX + NowPlayingTokens.columnPadding, (size.width - fp.cover) / 2, f)!;
      final baseY = fp == null ? budget.topBar : lerpDouble(budget.topBar, fp.top, f)!;
      layoutChild(_Slot.cover, BoxConstraints.tight(Size.square(math.max(0, coverSize))));
      positionChild(
        _Slot.cover,
        Offset(lerpDouble(baseX, x0 + _dockedCoverX, g)!, lerpDouble(baseY, _dockedCoverY, g)!),
      );
    }
    if (hasChild(_Slot.spine)) {
      // The spine: the band a height-capped cover leaves before the rating bar.
      final band = stageSpineBand(budget);
      final end = restX + budget.stageWidth - NowPlayingTokens.columnPadding - budget.ratingColumn;
      layoutChild(_Slot.spine, BoxConstraints.tight(Size(band, budget.cover)));
      positionChild(_Slot.spine, Offset(end - NowPlayingEffectTokens.spineAirBeforeRating - band, s.topBar));
    }
    if (hasChild(_Slot.rating)) {
      layoutChild(_Slot.rating, BoxConstraints.tight(Size(budget.ratingColumn, budget.cover)));
      positionChild(
        _Slot.rating,
        Offset(restX + budget.stageWidth - NowPlayingTokens.columnPadding - budget.ratingColumn, s.topBar),
      );
    }

    final tabsTop = s.topBar + s.coverRow + s.coverGap;
    if (hasChild(_Slot.tabs)) {
      layoutChild(_Slot.tabs, BoxConstraints.tight(Size(w, math.max(0, s.tabs))));
      positionChild(_Slot.tabs, Offset(x0, tabsTop));
    }

    final lyricsTop = tabsTop + s.tabs + s.tabGap;
    final lyrics = math.max(0.0, size.height - imeLift - lyricsTop - s.controls - heroH - accessoryH);
    // The resting window keeps the resting width (no re-wrap while focus narrows the column).
    layoutChild(_Slot.lyricsWindow, BoxConstraints.tight(Size(budget.stageWidth, lyrics)));
    // One line (its line seated in the window's middle): the window starts a cover gap under the cover
    // and ends on the PLAY row, so at rest it rises by half that gap and the line sits midway between
    // the cover's bottom edge and the transport's top (Android a56df33, owner 2026-11-30). The gap's
    // own stage interpolation carries it into Expanded; toward focus the rise gives way.
    final oneLineRise = budget.lyricFrame == LyricFrame.oneLine ? s.coverGap * (1 - f) / 2 : 0.0;
    positionChild(_Slot.lyricsWindow, Offset(restX, lyricsTop - oneLineRise));
    if (hasChild(_Slot.lyricsFocus) && fp != null) {
      // Laid out at its focus width; at ease it runs on under the transport's first row.
      final runOn = atEase.value.clamp(0.0, 1.0) * (NowPlayingTokens.controlSize + NowPlayingTokens.controlRowGap);
      layoutChild(_Slot.lyricsFocus, BoxConstraints.tight(Size(fp.stageWidth, math.max(0, fp.lyrics + runOn))));
      positionChild(_Slot.lyricsFocus, Offset((size.width - fp.stageWidth) / 2, lyricsTop));
    }
    if (hasChild(_Slot.lyricsFull)) {
      // Laid out at its FINAL height always; only clipped / moved during the reshape.
      final fullH = math.max(
        0.0,
        full.lyrics - imeLift - fullBarExtra + full.hero * y + collapse * LyricToolsMetrics.expandedAccessory,
      );
      layoutChild(_Slot.lyricsFull, BoxConstraints.tight(Size(budget.stageWidth, fullH)));
      positionChild(_Slot.lyricsFull, Offset(restX, lyricsTop + (lyrics - fullH)));
    }

    final controlsTop = lyricsTop + lyrics;
    final controlsH = math.max(budget.controls, fp?.controls ?? 0);
    layoutChild(_Slot.controls, BoxConstraints.tightFor(width: w, height: controlsH));
    positionChild(_Slot.controls, Offset(x0, controlsTop));

    final heroTop = controlsTop + s.controls;
    final wider = spread * ink.inkPose * (1 - d);
    layoutChild(_Slot.hero, BoxConstraints.tight(Size(w + 2 * wider, heroH)));
    positionChild(_Slot.hero, Offset(x0 - wider, heroTop));

    layoutChild(_Slot.accessory, BoxConstraints.tight(Size(w, accessoryH)));
    positionChild(_Slot.accessory, Offset(x0, heroTop + heroH));
  }

  @override
  bool shouldRelayout(_StageDelegate old) =>
      old.budget != budget ||
      old.focusPose != focusPose ||
      old.detail != detail ||
      old.focus != focus ||
      old.atEase != atEase ||
      old.page != page ||
      old.heroYield != heroYield ||
      old.barHeight != barHeight ||
      old.askSlot != askSlot ||
      old.imeLift != imeLift ||
      old.toolsCollapse != toolsCollapse ||
      old.ink != ink ||
      old.spread != spread;
}

/// The spine's band between the resting cover and the rating bar ([spineBand]); 0: none.
double stageSpineBand(StageColumnBudget budget) =>
    spineBand(budget.stageWidth - 2 * NowPlayingTokens.columnPadding - budget.ratingColumn - budget.cover);

/// The spine beside a resting cover ([length] its side), in a band [thickness] wide.
class _CoverSpine extends ConsumerWidget {
  const _CoverSpine({required this.state, required this.length, required this.thickness});

  final NowPlayingContent state;
  final double length;
  final double thickness;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final track = state.track;
    final dark = Theme.of(context).brightness == Brightness.dark;
    return NowPlayingSpine(
      items: spineItems(
        // The cached About rows only: the spine never asks the AI.
        entries: switch (ref.watch(nowPlayingAboutProvider.select((a) => a.about))) {
          AboutReady(:final entries) => entries,
          _ => const [],
        },
        credits: state.lyricCredits,
        facts: SpineSourceFacts.of(track),
        albumName: track.album ?? '',
        artist: track.artist ?? '',
        title: track.title ?? '',
        labels: SpineLabels.of(context),
      ),
      songKey: state.songKey,
      length: length,
      thickness: thickness,
      // It stands where the dark room glows brightest: the page's own ink, the label less far back.
      ink: dark ? Theme.of(context).colorScheme.onSurface : null,
      quiet: dark ? 0.8 : 0.6,
    );
  }
}

/// The room two columns leave between the cover and the rating column, which stays at the stack's end
/// (NowPlayingScreen.kt coverWithRating): the spine reads the song in it. It closes as Focus opens ([away]).
class _BesideCoverSpine extends StatelessWidget {
  const _BesideCoverSpine({required this.length, required this.room, required this.away, required this.spine});

  /// The spine in a two-column stack's [room], built once: Focus rebuilds the space around it every frame.
  static Widget of({required NowPlayingContent state, required double length, required double room}) =>
      _CoverSpine(state: state, length: length, thickness: spineBand(room));

  final double length;
  final Widget spine;

  /// From the cover to the rating column.
  final double room;
  final double away;

  @override
  Widget build(BuildContext context) {
    final band = spineBand(room);
    if (band <= 0) return const SizedBox.shrink();
    // The rating keeps its own gap in the row; the band reaches into it as far as its air allows.
    const reach = NowPlayingTokens.ratingGap - NowPlayingEffectTokens.spineAirBeforeRating;
    return SizedBox(
      width: (room - NowPlayingTokens.ratingGap) * (1 - away),
      child: Transform.translate(
        offset: Offset(Directionality.of(context) == TextDirection.ltr ? reach : -reach, 0),
        child: ClipRect(
          child: OverflowBox(
            alignment: AlignmentDirectional.topEnd,
            minWidth: band,
            maxWidth: band,
            minHeight: length,
            maxHeight: length,
            child: IgnorePointer(
              ignoring: away > 0.5,
              child: Opacity(
                opacity: (1 - away).clamp(0.0, 1.0),
                child: spine,
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// What steps away in focus (FocusRetreat.kt): [progress] 0 = here, 1 =
/// gone. It fades over the first 1/1.4 of the way, moves by [shift], and
/// stops taking taps once mostly gone.
class _Retreat extends StatelessWidget {
  const _Retreat({required this.progress, required this.child, this.shift = Offset.zero});

  final Animation<double> progress;
  final Offset shift;
  final Widget child;

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: progress,
    child: child,
    builder: (context, child) {
      final p = progress.value.clamp(0.0, 1.0);
      final fade = math.min(1.0, p * NowPlayingFocusTokens.retreatFadeRate);
      return IgnorePointer(
        ignoring: p > 0.5,
        child: Opacity(
          opacity: (1 - fade * fade * (3 - 2 * fade)).clamp(0.0, 1.0),
          child: Transform.translate(offset: shift * p, child: child),
        ),
      );
    },
  );
}

class _Stage extends ConsumerWidget {
  const _Stage({
    required this.budget,
    required this.focus,
    required this.spread,
    required this.atEase,
    required this.state,
    required this.controller,
    required this.pressed,
    required this.autoFollow,
    required this.windowTop,
    required this.notes,
    required this.page,
    required this.pageTarget,
    required this.onSelectPage,
    required this.onPageDrag,
    required this.onPageDragEnd,
    required this.onWrite,
    required this.heroYield,
    required this.barHeight,
    required this.askSlot,
    required this.onBarHeight,
    required this.imeLift,
    required this.toolsAway,
  });

  final StageColumnBudget budget;

  /// The idle lyric tools stepping away (0 → 1).
  final Animation<double> toolsAway;

  /// The focus pose, or null: the cover is a plain image (no tap).
  final StageFocusPose? focus;

  /// How much wider the title is set on the ink, each side.
  final double spread;
  final Animation<double> atEase;
  final NowPlayingContent state;
  final NowPlayingOverlayController controller;
  final ValueNotifier<TransportKey> pressed;
  final ValueNotifier<bool> autoFollow;
  final double windowTop;
  final NowPlayingNotes notes;
  final Animation<double> page;
  final NowPlayingDetailPage pageTarget;
  final void Function(NowPlayingDetailPage page) onSelectPage;
  final void Function(double dx, double width) onPageDrag;
  final void Function(double velocity, double width) onPageDragEnd;
  final VoidCallback onWrite;
  final Animation<double> heroYield;
  final Animation<double> barHeight;
  final Animation<double> askSlot;
  final ValueChanged<double> onBarHeight;
  final double imeLift;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    // Rebuild on stage / open changes (not per frame).
    NowPlayingOverlayScope.maybeOf(context);
    final vm = ref.read(nowPlayingViewModelProvider.notifier);
    final clock = ref.watch(playheadClockProvider);
    final detail = controller.detail.animation;
    final ink = FocusInkScope.maybeOf(context)!;
    final focusAnim = ink.poseOf;
    final compact = _Mapped(detail, (d) => (1 - d).clamp(0.0, 1.0));
    final expandedStage = controller.stage == NowPlayingStage.expanded;
    final inFocus = controller.stage == NowPlayingStage.immersive;
    final restStage = controller.stage == NowPlayingStage.compact;
    final focusPose = focus;
    final track = state.track;
    // The one-line lyric row is not a pager page: no swipe over it.
    final compactSwipe = budget.lyricFrame == LyricFrame.list;
    final oneLine = budget.lyricFrame == LyricFrame.oneLine;
    // Select mode: taps pick lines, the pager holds still.
    final selecting = LyricToolsScope.maybeOf(context)?.selection.active ?? false;
    final lyricsPage = pageTarget == NowPlayingDetailPage.lyrics;
    // Focus shown (0 = rest), less the Expanded share; what retreats with it.
    double focusShown() => focusPose == null
        ? 0
        : (ink.chrome.value * (1 - controller.detail.value.clamp(0.0, 1.0)));
    final retreat = _Derived([ink.chrome, detail], focusShown);
    final ratingRetreat = _Derived([ink.chrome, detail], () {
      final f = focusPose == null ? 0.0 : ink.chrome.value;
      return math.max(f, controller.detail.value.clamp(0.0, 1.0));
    });
    // The resting window gives way to the Expanded list and to the focus list, or to the ink's lines as those come.
    final windowShown = _Derived([focusAnim, detail, ink.lyricsOwned, ink.linesFailed], () {
      final f = focusPose == null
          ? 0.0
          : ink.route == FocusInkRoute.ink && !ink.linesFailed.value
          ? ink.lyricsOwned.value
          : ink.pose.value;
      return ((1 - controller.detail.value.clamp(0.0, 1.0)) * (1 - f)).clamp(0.0, 1.0);
    });
    // The app's own focus list shows only where the ink has no lines; under the ink it is the screen reader's.
    final focusListShown = _Derived([focusAnim, detail, ink.lyricsOwned, ink.linesFailed], () {
      if (ink.route == FocusInkRoute.ink && !ink.linesFailed.value) return 0;
      final f = focusPose == null ? 0.0 : ink.pose.value * (1 - controller.detail.value.clamp(0.0, 1.0));
      return _smooth(0.15, 1, f) * (1 - ink.lyricsOwned.value);
    });
    final coverTap = expandedStage
        ? controller.stepBackStage
        : (focusPose != null || inFocus ? controller.toggleFocus : null);

    // Idle tools collapse their slot and the title sinks onto it: the first
    // tap where title + tools stood only wakes the tools.
    return LyricToolsWakeGuard(
      enabled: expandedStage && lyricsPage,
      band: budget.hero + LyricToolsMetrics.expandedAccessory,
      child: CustomMultiChildLayout(
        delegate: _StageDelegate(
          budget: budget,
          focusPose: focusPose,
          focus: focusAnim,
          atEase: atEase,
          detail: detail,
          page: page,
          heroYield: heroYield,
          barHeight: barHeight,
          askSlot: askSlot,
          imeLift: imeLift,
          toolsCollapse: toolsAway,
          ink: ink,
          spread: spread,
        ),
        children: [
          LayoutId(
            id: _Slot.topBar,
            child: _Retreat(
              progress: retreat,
              shift: const Offset(0, -NowPlayingFocusTokens.retreatLift),
              child: _TopBar(
                controller: controller,
                context0: state.context,
                onContextTap: _contextTarget(state.context, controller),
                // Only where the budget folds the resting lyrics to one line do the text tabs ride
                // the top bar's end (NowPlayingChrome.tabsInTopBar), and only with the expanded page:
                // they arrive with the docked cover as it expands (alpha = its progress, a short rise)
                // and leave with it on collapse (owner 2026-11-30: at rest the three tabs up in the
                // corner read odd; 2026-11-27 had kept them there). Not laid out while hidden, so the
                // context label has the bar at rest; not tappable unless expanded.
                trailing: [
                  if (NowPlayingChrome.tabsInTopBar(lyricOneLine: oneLine))
                    AnimatedBuilder(
                      animation: detail,
                      builder: (context, child) {
                        final d = detail.value.clamp(0.0, 1.0);
                        if (d < NowPlayingTokens.topBarTabsShownFrom) return const SizedBox.shrink();
                        return IgnorePointer(
                          ignoring: !expandedStage,
                          child: Opacity(
                            opacity: d,
                            child: Transform.translate(
                              offset: Offset(0, NowPlayingTokens.topBarTabsRise * (1 - d)),
                              child: child,
                            ),
                          ),
                        );
                      },
                      child: ConstrainedBox(
                        // The context label keeps a little room; a narrow bar scales the tabs down a touch.
                        constraints: BoxConstraints(maxWidth: math.max(0.0, budget.stageWidth - _topBarTabsReserve)),
                        child: FittedBox(
                          fit: BoxFit.scaleDown,
                          alignment: AlignmentDirectional.centerEnd,
                          child: NowPlayingTextTabs(
                            key: const ValueKey('np-topbar-tabs'),
                            selected: pageTarget,
                            onSelect: onSelectPage,
                          ),
                        ),
                      ),
                    ),
                ],
              ),
            ),
          ),
          if (!budget.coverHidden)
            LayoutId(
              id: _Slot.cover,
              child: FlightSlot(
                element: FlightElement.cover,
                pill: false,
                child: _StageCover(
                  state: state,
                  detail: detail,
                  requestEdge: math.max(budget.cover, focusPose?.cover ?? 0),
                  onTap: coverTap,
                  onLongPress: () => _coverMenu(context, controller, state.track),
                ),
              ),
            ),
          if (!budget.coverHidden)
            LayoutId(
              id: _Slot.rating,
              child: IgnorePointer(
                ignoring: !restStage,
                child: AnimatedBuilder(
                  animation: ratingRetreat,
                  builder: (context, child) {
                    final r = ratingRetreat.value.clamp(0.0, 1.0);
                    return Opacity(
                      opacity: 1 - r,
                      child: Transform.translate(
                        offset: Offset(NowPlayingFocusTokens.ratingRetreatShift * r, 0),
                        child: child,
                      ),
                    );
                  },
                  child: RatingColumn(
                    rating: state.rating,
                    songKey: state.songKey,
                    starred: state.isStarred,
                    canFavorite: state.canFavorite,
                    onCommit: vm.commitRating,
                    onClear: () => _clearRatingWithUndo(context, ref, vm),
                    onToggleFavorite: vm.toggleFavorite,
                  ),
                ),
              ),
            ),
          // Short windows: the spine reads the song in the band beside the cover (书脊).
          if (!budget.coverHidden && stageSpineBand(budget) > 0)
            LayoutId(
              id: _Slot.spine,
              child: IgnorePointer(
                ignoring: !restStage,
                child: FadeTransition(
                  opacity: _Mapped(ratingRetreat, (r) => (1 - r).clamp(0.0, 1.0)),
                  child: _CoverSpine(state: state, length: budget.cover, thickness: stageSpineBand(budget)),
                ),
              ),
            ),
          LayoutId(
            id: _Slot.tabs,
            child: ClipRect(
              child: _Retreat(
                progress: retreat,
                // The text tabs at rest, the 52 tab group expanded (none on one-line windows: their
                // tabs ride the top bar). The lyric tools never ride this row.
                child: StageTabs(selected: pageTarget, detail: detail, onSelect: onSelectPage),
              ),
            ),
          ),
          LayoutId(
            id: _Slot.lyricsWindow,
            child: IgnorePointer(
              ignoring: !restStage,
              child: FadeTransition(
                opacity: windowShown,
                child: _PagerSurface(
                  page: page,
                  swipe: compactSwipe,
                  onDrag: onPageDrag,
                  onDragEnd: onPageDragEnd,
                  onTap: controller.expandStage,
                  lyrics: LyricsSurfaceReporter(
                    primary: lyricsPage && !oneLine && restStage,
                    landingFromTop: NowPlayingEffectTokens.lyricsWindowLandingFromTop,
                    // 16:9: a line that holds turns the row into the unfold hint, once a day.
                    child: LyricIdleHint(
                      enabled: oneLine && lyricsPage && restStage,
                      lyrics: state.lyrics,
                      songKey: state.songKey,
                      clock: clock,
                      child: LyricsView(
                        key: const ValueKey('np-lyrics-window'),
                        mode: LyricsListMode.window,
                        oneLine: oneLine,
                        lyrics: state.lyrics,
                        songKey: state.songKey,
                        clock: clock,
                        onSeek: _lineSeek(context, vm),
                      ),
                    ),
                  ),
                  about: _AboutCompactPage(controller: controller, track: track, pullDown: _pullDown(controller)),
                  note: ListenableBuilder(
                    listenable: notes,
                    builder: (context, _) => NoteCompactPane(notes: notes.notes, clock: clock),
                  ),
                ),
              ),
            ),
          ),
          if (focusPose != null && (inFocus || controller.focus.value > 0.01))
            LayoutId(
              id: _Slot.lyricsFocus,
              child: IgnorePointer(
                ignoring: !inFocus,
                child: FadeTransition(
                  opacity: focusListShown,
                  alwaysIncludeSemantics: inFocus,
                  child: GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    // A tap on the focus lyrics opens them (the lyric window's tap).
                    onTap: controller.expandStage,
                    child: LyricsSurfaceReporter(
                      primary: false,
                      landingFromTop: NowPlayingEffectTokens.lyricsWindowLandingFromTop,
                      child: LyricsView(
                        mode: LyricsListMode.focus,
                        lyrics: state.lyrics,
                        songKey: state.songKey,
                        clock: clock,
                        onSeek: _lineSeek(context, vm),
                        upNext: state.upNext,
                        durationMs: state.durationMs,
                        horizontalInset: focusPose.lyricInset,
                      ),
                    ),
                  ),
                ),
              ),
            ),
          if (expandedStage || controller.detail.value > 0.01)
            LayoutId(
              id: _Slot.lyricsFull,
              child: AnimatedBuilder(
                animation: detail,
                builder: (context, child) {
                  final d = detail.value.clamp(0.0, 1.0);
                  return Opacity(
                    opacity: ((d - 0.1) / 0.6).clamp(0.0, 1.0),
                    child: Transform.scale(scale: 0.96 + 0.04 * d, child: child),
                  );
                },
                // Closed, it may stay in the tree until something rebuilds the stage: unseen, over the rating column.
                child: IgnorePointer(
                  ignoring: !expandedStage,
                  child: _PagerSurface(
                    page: page,
                    swipe: expandedStage && !selecting,
                    onDrag: onPageDrag,
                    onDragEnd: onPageDragEnd,
                    lyrics: LyricsSurfaceReporter(
                      primary: lyricsPage && expandedStage,
                      landingFromTop: NowPlayingEffectTokens.lyricsPageLandingFromTop,
                      child: LyricsView(
                        mode: LyricsListMode.full,
                        showTranslation: state.showTranslation,
                        lyrics: state.lyrics,
                        songKey: state.songKey,
                        clock: clock,
                        onSeek: _lineSeek(context, vm),
                        title: state.track.title,
                        artist: state.track.artist,
                        autoFollow: autoFollow,
                        upNext: state.upNext,
                        durationMs: state.durationMs,
                        windowTop:
                            windowTop +
                            NowPlayingTokens.topBarNominal +
                            NowPlayingTokens.coverGapMin +
                            (oneLine ? 0 : NowPlayingTokens.expandedTabRow + NowPlayingTokens.expandedTabGap),
                      ),
                    ),
                    about: _AboutFullPage(controller: controller, track: track),
                    note: NotePage(notes: notes, clock: clock),
                  ),
                ),
              ),
            ),
          LayoutId(
            id: _Slot.controls,
            child: IgnorePointer(
              ignoring: expandedStage,
              child: AnimatedBuilder(
                animation: detail,
                builder: (context, child) {
                  final d = detail.value.clamp(0.0, 1.0);
                  return Opacity(
                    opacity: 1 - d,
                    child: Transform.translate(offset: Offset(0, 48 * d), child: child),
                  );
                },
                child: Align(
                  alignment: Alignment.topCenter,
                  child: FocusInkControls(
                    away: atEase,
                    child: ListenableBuilder(
                    listenable: notes,
                    builder: (context, _) => TransportControls(
                      noteAnchorsMs: [for (final n in notes.notes) ?n.positionMs],
                      isPlaying: state.isPlaying,
                      isWavePlaying: state.isWavePlaying,
                      playMode: state.playMode,
                      clock: clock,
                      durationMs: state.durationMs,
                      labelsUnder: inFocus && focusPose != null ? focusPose.labelsUnderWave : budget.labelsUnderWave,
                      waveVisible: !expandedStage,
                      onPlayPause: vm.togglePlayPause,
                      onNext: vm.next,
                      onPrevious: vm.previous,
                      onSetPlayMode: vm.setPlayMode,
                      showPlayModeSplitOnFullCycle: ref.watch(playModeSplitHintProvider),
                      onShowedPlayModeSplit: ref.read(playModeSplitHintProvider.notifier).markShown,
                      onSeek: _barSeek(context, vm),
                      pressed: pressed,
                    ),
                  ),
                  ),
                ),
              ),
            ),
          ),
          LayoutId(
            id: _Slot.hero,
            child: _HeroYield(
              heroYield: heroYield,
              height: budget.hero,
              child: FocusInkTint(child: _Hero(
                title: track.title ?? '',
                explicit: track.isExplicit,
                artist: track.artist ?? '',
                onTitleTap: switch (track.albumId) {
                  final id? => () => _leaveTo(controller, (nav) => DetailRoutes.openAlbum(nav, id)),
                  null => null,
                },
                onArtistTap: switch (track.artistId) {
                  final id? => () => _leaveTo(
                    controller,
                    (nav) => DetailRoutes.openArtist(nav, id, name: track.artist),
                  ),
                  null => null,
                },
                isPlaying: state.isPlaying,
                pressed: pressed,
                oneLine: budget.heroOneLine,
              )),
            ),
          ),
          LayoutId(
            id: _Slot.accessory,
            child: _Accessory(
              controller: controller,
              compact: compact,
              retreat: retreat,
              onSkip: vm.skipTo,
              page: page,
              notes: notes,
              clock: clock,
              onWrite: onWrite,
              onBarHeight: onBarHeight,
            ),
          ),
        ],
      ),
    );
  }
}

/// The resting single column's pull-down hand-off (NowPlayingOverlayHost pullDownToClose): a page
/// scrolled to its top hands a further pull to the player's drag-to-dismiss. Not in the side panel, the
/// expanded page or the two columns (the latter two never show the resting page).
PullDownHandoff? _pullDown(NowPlayingOverlayController controller) =>
    controller.frame.presentation == NowPlayingPresentation.panel
    ? null
    : PullDownHandoff(
        dragged: () => controller.dragDy.value,
        onDrag: (dy) {
          controller.dragUpdate(dy);
        },
        onEnd: controller.dragEnd,
      );

/// A lyric line's seek: the background is told first — the player may
/// buffer at the new spot and that dip is the seek's, not a play/pause — and
/// a faint band lights at the tapped line (NowPlayingScreen seekToMsSettled).
ValueChanged<int> _lineSeek(BuildContext context, NowPlayingViewModel vm) => (ms) {
  NowPlayingSignalScope.maybeOf(context)
    ?..recordSeek()
    ..recordLineTap();
  vm.seekTo(ms);
};

/// The wave bar's seek: settled like any user seek (seekSettled).
ValueChanged<double> _barSeek(BuildContext context, NowPlayingViewModel vm) => (fraction) {
  NowPlayingSignalScope.maybeOf(context)?.recordSeek();
  vm.seekToFraction(fraction);
};

/// The cover's long-press: a ring closes in on the cover as its menu opens (ActionGlow.kt CoverHold).
void _coverMenu(BuildContext context, NowPlayingOverlayController controller, Track track) {
  final signal = NowPlayingSignalScope.maybeOf(context);
  signal?.glow(ActionGlowKind.coverHold, signal.cover.rect);
  showNowPlayingTrackMenu(context, controller, track, onSing: SingScope.read(context)?.openLyrics);
}

/// Closes the player, then opens a detail page on the app Navigator (the
/// player sits above it; Android NowPlayingScreen onAlbumClick /
/// onArtistClick / onPlaylistClick). The chrome's back entry detaches in a
/// microtask scheduled by the close, so the push is queued after it.
void _leaveTo(NowPlayingOverlayController controller, void Function(BuildContext navigator) open) {
  controller.close();
  scheduleMicrotask(() {
    final navigator = appNavigatorKey.currentContext;
    if (navigator != null && navigator.mounted) open(navigator);
  });
}

/// The playing song's long-press sheet (cover and pill): Go to album /
/// artist close the player first, Add to playlist runs over it, messages go
/// to the shell's snackbar.
/// [onSing] (the cover's own menu): the sheet can turn Sing on, and this brings its keys up.
Future<void> showNowPlayingTrackMenu(
  BuildContext context,
  NowPlayingOverlayController controller,
  Track track, {
  VoidCallback? onSing,
}) {
  final say = ProviderScope.containerOf(context, listen: false).read(playbackControllerProvider.notifier).showMessage;
  return showTrackMenuSheet(
    context,
    track: track,
    nowPlaying: true,
    onSing: onSing,
    onGoToAlbum: (id) => _leaveTo(controller, (nav) => DetailRoutes.openAlbum(nav, id)),
    onGoToArtist: (id) => _leaveTo(controller, (nav) => DetailRoutes.openArtist(nav, id, name: track.artist)),
    onAddToPlaylist: (tracks) {
      final nav = appNavigatorKey.currentContext;
      if (nav != null) addToPlaylistFlow(nav, tracks);
    },
    onMessage: say,
  );
}

/// PLAYING FROM's destination: the album, artist or playlist the play
/// started from; null (not tappable) for none / Favorites.
VoidCallback? _contextTarget(PlaybackContext context, NowPlayingOverlayController controller) => switch (context) {
  AlbumPlaybackContext(:final albumId) => () => _leaveTo(controller, (nav) => DetailRoutes.openAlbum(nav, albumId)),
  ArtistPlaybackContext(:final artistId, :final name) => () => _leaveTo(
    controller,
    (nav) => DetailRoutes.openArtist(nav, artistId, name: name),
  ),
  PlaylistPlaybackContext(:final playlistId) => () => _leaveTo(
    controller,
    (nav) => DetailRoutes.openPlaylist(nav, playlistId),
  ),
  NoPlaybackContext() || FavoritesPlaybackContext() => null,
};

/// The resting cover (16 dp continuous corners, no stroke), flying to the
/// 44 dp docked thumb as the stage expands (radius 16 → 8). Decoded once at
/// the resting size so the flight never reloads it. Song changes print in
/// through CoverSwap's screen-print halftone on the slow artworkDissolve
/// spring, from the side the song came from (ArtworkReveal.DotDissolve).
class _StageCover extends StatelessWidget {
  const _StageCover({
    required this.state,
    required this.detail,
    required this.requestEdge,
    required this.onTap,
    required this.onLongPress,
  });

  final NowPlayingContent state;
  final Animation<double> detail;
  final double requestEdge;

  /// Tap: focus / step back (null: the cover takes no tap).
  final VoidCallback? onTap;

  /// Long-press and right click: the song sheet for the playing song
  /// (showTrackMenuSheet, nowPlaying: true). Every NP cover has it.
  final VoidCallback onLongPress;

  @override
  Widget build(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final px = (requestEdge * MediaQuery.devicePixelRatioOf(context)).round();
    final cover = Semantics(
      image: true,
      label: strings.cdAlbumCover,
      child: LayoutBuilder(
        builder: (context, constraints) {
          final edge = constraints.maxWidth;
          return AnimatedBuilder(
            animation: detail,
            builder: (context, _) {
              final radius = lerpDouble(ShapeTokens.nowPlayingCover, 8, _smooth(0, 1, detail.value.clamp(0.0, 1.0)))!;
              final cover = state.track.coverArt;
              final glyph = Center(
                child: Icon(YoinSymbols.playArrow, size: edge * 0.3, color: colors.onSurfaceVariant),
              );
              if (cover == null) {
                return ClipRSuperellipse(
                  borderRadius: BorderRadius.circular(radius),
                  child: ColoredBox(color: colors.surfaceContainerHighest, child: glyph),
                );
              }
              return Consumer(
                builder: (context, ref, _) => CoverSwap(
                  cover: cover,
                  size: edge,
                  radius: radius,
                  requestSize: px,
                  // The pill's decode (in memory): under a cold first load.
                  fallbackRequestSize: (pillCoverRequestDp * MediaQuery.devicePixelRatioOf(context)).round(),
                  spring: CoverSwap.artworkDissolve,
                  reveal: ArtworkReveal.dotDissolve,
                  direction: ref.watch(coverSkipDirectionProvider),
                  fallback: ColoredBox(color: colors.surfaceContainerHighest, child: glyph),
                ),
              );
            },
          );
        },
      ),
    );
    // One detector for tap, long-press and right click (two-finger tap): a
    // nested tap detector around it never competes for the press.
    // The focus field opens out from where the cover sits.
    final signal = NowPlayingSignalScope.maybeOf(context);
    return GestureDetector(
      key: const ValueKey('np-stage-cover'),
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      onLongPress: onLongPress,
      onSecondaryTap: onLongPress,
      child: FocusInkOwned(
        of: FocusInkOwned.cover,
        child: signal == null ? cover : ReportBounds(probe: signal.cover, child: cover),
      ),
    );
  }
}

/// The hero's horizontal breathing scale (title, artist): held > playing >
/// paused, gentler under reduced motion. The shared flight lands on the
/// same values so the hand-over to the real text doesn't jump.
({double title, double artist}) heroRestScale({required bool playing, bool held = false, bool reduced = false}) => held
    ? (title: reduced ? 1.02 : 1.05, artist: reduced ? 1.015 : 1.04)
    : playing
    ? (title: reduced ? 1.01 : 1.03, artist: reduced ? 1.008 : 1.02)
    : (title: reduced ? 0.99 : 0.97, artist: reduced ? 0.992 : 0.98);

/// Chevron + "PLAYING FROM …". The chevron turns 180° with the drag and 90°
/// with the stage (Expanded: points back).
class _TopBar extends StatelessWidget {
  const _TopBar({
    required this.controller,
    required this.context0,
    this.onContextTap,
    this.onClose,
    this.subline,
    this.trailing = const [],
  });

  final NowPlayingOverlayController controller;
  final PlaybackContext context0;

  /// The chevron's action when it is not the layered back (the two columns
  /// close outright; back steps to the panel).
  final VoidCallback? onClose;

  /// "Title - Artist" under the label where the window is too short for the
  /// two columns' title block.
  final String? subline;

  /// Icons before the panel toggle (the two columns' Queue and Write).
  final List<Widget> trailing;

  /// Opens where the play started (null: not a place).
  final VoidCallback? onContextTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final strings = NowPlayingStrings.of(context);
    final (kind, name) = switch (context0) {
      AlbumPlaybackContext(:final name) => (strings.fromAlbum, name),
      PlaylistPlaybackContext(:final name) => (strings.fromPlaylist, name),
      ArtistPlaybackContext(:final name) => (strings.fromArtist, name),
      NoPlaybackContext() || FavoritesPlaybackContext() => (strings.fromNowPlaying, null),
    };
    final expanded = controller.stage == NowPlayingStage.expanded;
    return Align(
      alignment: Alignment.bottomLeft,
      child: SizedBox(
        height: math.max(NowPlayingTokens.topBarMin, 48),
        child: Padding(
          padding: const EdgeInsetsDirectional.only(start: 4, end: NowPlayingTokens.columnPadding),
          child: Row(
            children: [
              Semantics(
                button: true,
                label: expanded ? strings.cdBackNowPlaying : strings.cdCloseNowPlaying,
                excludeSemantics: true,
                child: IconButton(
                  tooltip: expanded ? strings.cdBackNowPlaying : strings.cdCloseNowPlaying,
                  onPressed: onClose ?? controller.onChevron,
                  icon: AnimatedBuilder(
                    animation: Listenable.merge([controller.dragDy.animation, controller.detail.animation]),
                    builder: (context, child) => Transform.rotate(
                      angle:
                          math.pi * controller.dismissFraction + math.pi / 2 * controller.detail.value.clamp(0.0, 1.0),
                      child: child,
                    ),
                    child: Icon(
                      YoinSymbols.chevronDown,
                      size: NowPlayingTokens.chevronGlyph,
                      color: colors.onSurfaceVariant,
                    ),
                  ),
                ),
              ),
              const SizedBox(width: 4),
              // The docked cover's slot opens with the stage (the cover itself is laid out by the stage).
              AnimatedBuilder(
                animation: controller.detail.animation,
                builder: (context, _) => SizedBox(
                  width:
                      48 * _smooth(0, 1, controller.detail.value.clamp(0.0, 1.0)) +
                      10 * controller.detail.value.clamp(0.0, 1.0),
                ),
              ),
              Expanded(
                child: GestureDetector(
                  behavior: HitTestBehavior.opaque,
                  onTap: onContextTap,
                  child: name == null
                      ? Text(
                          kind,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: text.labelSmall!.copyWith(color: colors.onSurfaceVariant.withValues(alpha: 0.72)),
                        )
                      : Column(
                          mainAxisAlignment: MainAxisAlignment.center,
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              kind,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: text.labelSmall!.copyWith(color: colors.onSurfaceVariant.withValues(alpha: 0.55)),
                            ),
                            Text(
                              name,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: text.labelMedium!.copyWith(color: colors.onSurface),
                            ),
                            if (subline != null)
                              Text(
                                subline!,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: text.labelSmall!.copyWith(color: colors.onSurfaceVariant),
                              ),
                          ],
                        ),
                ),
              ),
              ...trailing,
              if (controller.frame.panelFamily) _PanelToggle(controller: controller),
            ],
          ),
        ),
      ),
    );
  }
}

/// The panel's corner button: Full (the enlarged phone on Medium, the two
/// columns on Wide), or back to the side panel (PanelToggleButton).
class _PanelToggle extends StatelessWidget {
  const _PanelToggle({required this.controller});

  final NowPlayingOverlayController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final strings = NowPlayingStrings.of(context);
    final full = controller.fullscreen;
    return SizedBox.square(
      dimension: NowPlayingPanelTokens.toggleSize,
      child: IconButton.filledTonal(
        padding: EdgeInsets.zero,
        style: IconButton.styleFrom(
          backgroundColor: colors.secondaryContainer,
          foregroundColor: colors.onSecondaryContainer,
        ),
        tooltip: full ? strings.cdBackToPanel : strings.cdFullScreen,
        onPressed: () {
          YoinHaptics.click();
          controller.toggleFullscreen();
        },
        icon: Icon(full ? YoinSymbols.closeFullscreen : YoinSymbols.openInFull, size: 20),
      ),
    );
  }
}

/// Artist over the marquee title, both stretched in X from the start edge
/// by the play state (title 1.05 held / 1.03 playing / 0.97 paused; artist
/// 1.04 / 1.02 / 0.98; reduced motion 1.02 / 1.01 / 0.99 and 1.015 / 1.008 /
/// 0.992) on the Expressive slow spatial spring.
class _Hero extends StatefulWidget {
  const _Hero({
    required this.title,
    required this.artist,
    required this.isPlaying,
    required this.pressed,
    required this.oneLine,
    this.onTitleTap,
    this.onArtistTap,
    this.explicit = false,
  });

  final String title;
  final String artist;

  /// The song is marked explicit: the hero "E" after the title (NowPlayingExplicitLine).
  final bool explicit;

  /// The title opens the album, the artist line the artist (null: no id).
  final VoidCallback? onTitleTap;
  final VoidCallback? onArtistTap;
  final bool isPlaying;
  final ValueNotifier<TransportKey> pressed;
  final bool oneLine;

  @override
  State<_Hero> createState() => _HeroState();
}

class _HeroState extends State<_Hero> with TickerProviderStateMixin {
  // Mounted at rest (no 1 → 0.97 squeeze while the shared flight lands on it:
  // the flight draws the same rest scale, so the hand-over is seamless).
  late final SpringValue _title = SpringValue(
    vsync: this,
    initial: heroRestScale(playing: widget.isPlaying).title,
    spring: YoinSprings.slowSpatial,
  );
  late final SpringValue _artist = SpringValue(
    vsync: this,
    initial: heroRestScale(playing: widget.isPlaying).artist,
    spring: YoinSprings.slowSpatial,
  );

  @override
  void initState() {
    super.initState();
    widget.pressed.addListener(_retarget);
    WidgetsBinding.instance.addPostFrameCallback((_) => _retarget());
  }

  @override
  void didUpdateWidget(_Hero oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.pressed != widget.pressed) {
      oldWidget.pressed.removeListener(_retarget);
      widget.pressed.addListener(_retarget);
    }
    _retarget();
  }

  NowPlayingOverlayController? _overlay;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    // The shared flight lands on these springs' live values.
    final overlay = NowPlayingOverlayScope.read(context);
    if (overlay != _overlay) {
      _unregister();
      _overlay = overlay;
      overlay?.flightKeys.heroScale[FlightElement.title] = _title.animation;
      overlay?.flightKeys.heroScale[FlightElement.artist] = _artist.animation;
    }
  }

  void _unregister() {
    final scales = _overlay?.flightKeys.heroScale;
    if (scales == null) return;
    if (scales[FlightElement.title] == _title.animation) scales.remove(FlightElement.title);
    if (scales[FlightElement.artist] == _artist.animation) scales.remove(FlightElement.artist);
  }

  @override
  void dispose() {
    _unregister();
    widget.pressed.removeListener(_retarget);
    _title.dispose();
    _artist.dispose();
    super.dispose();
  }

  void _retarget() {
    if (!mounted) return;
    final reduced = MediaQuery.disableAnimationsOf(context);
    final held = widget.pressed.value != TransportKey.none;
    final playing = widget.isPlaying;
    final spring = reduced ? YoinSprings.standardFastSpatial : YoinSprings.slowSpatial;
    _title.spring = spring;
    _artist.spring = spring;
    final target = heroRestScale(playing: playing, held: held, reduced: reduced);
    _title.animateTo(target.title);
    _artist.animateTo(target.artist);
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final artistStyle = text.titleMedium!.copyWith(
      fontSize: text.titleMedium!.fontSize! * 0.9,
      height: (text.titleMedium!.height ?? 1.5) / 0.9,
      color: colors.onSurfaceVariant,
    );
    final titleStyle = text.displaySmall!.copyWith(color: colors.onSurface);
    final artist = GestureDetector(
      onTap: widget.onArtistTap,
      child: FlightSlot(
        element: FlightElement.artist,
        pill: false,
        child: AnimatedBuilder(
          animation: _artist.animation,
          builder: (context, child) =>
              Transform.scale(scaleX: _artist.value, alignment: AlignmentDirectional.centerStart, child: child),
          child: Text(widget.artist, maxLines: 1, overflow: TextOverflow.ellipsis, style: artistStyle),
        ),
      ),
    );
    final title = GestureDetector(
      onTap: widget.onTitleTap,
      child: NowPlayingExplicitLine(
        text: widget.title,
        style: titleStyle,
        explicit: widget.explicit,
        stretch: _title.animation,
        child: ClipRect(
          child: FlightSlot(
            element: FlightElement.title,
            pill: false,
            child: AnimatedBuilder(
              animation: _title.animation,
              builder: (context, child) =>
                  Transform.scale(scaleX: _title.value, alignment: AlignmentDirectional.centerStart, child: child),
              child: Marquee(
                key: ValueKey(widget.title),
                text: widget.title,
                style: titleStyle,
                edgeFade: heroTitleEdgeFade,
                stretch: heroRestScale(playing: true, held: true, reduced: true).title,
                probe: _overlay?.flightKeys.heroTitleMarquee,
              ),
            ),
          ),
        ),
      ),
    );
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: NowPlayingTokens.columnPadding),
      child: widget.oneLine
          ? LayoutBuilder(
              builder: (context, row) {
                final artistMost = MediaQuery.sizeOf(context).width * NowPlayingTokens.heroOneLineArtistShare;
                final artistWidth = math.min(artistMost, _lineWidth(context, widget.artist, artistStyle));
                final titleRoom = row.maxWidth - NowPlayingTokens.heroOneLineGap - artistWidth;
                final titleLine = nowPlayingTitleWidth(
                  context,
                  text: widget.title,
                  style: titleStyle,
                  explicit: widget.explicit,
                );
                final sign = Directionality.of(context) == TextDirection.ltr ? -1.0 : 1.0;
                return Row(
                  crossAxisAlignment: CrossAxisAlignment.baseline,
                  textBaseline: TextBaseline.alphabetic,
                  children: [
                    // The title keeps the row's room (its marquee, its flight to the bar) ...
                    Expanded(child: title),
                    const SizedBox(width: NowPlayingTokens.heroOneLineGap),
                    // ... and the artist stands right after its last letter, riding its stretch, up to the row's end.
                    AnimatedBuilder(
                      animation: _title.animation,
                      builder: (context, child) => Transform.translate(
                        offset: Offset(
                          sign * math.max(0, titleRoom - titleLine.text * _title.value - titleLine.badge),
                          0,
                        ),
                        child: child,
                      ),
                      child: ConstrainedBox(
                        constraints: BoxConstraints(maxWidth: artistMost),
                        child: artist,
                      ),
                    ),
                  ],
                );
              },
            )
          : Column(
              mainAxisAlignment: MainAxisAlignment.center,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                // The format tags beside the artist ("FLAC 16/44.1", "MP3 320"): what arrives.
                Row(
                  children: [
                    Flexible(child: artist),
                    const NowPlayingFormatTags(),
                  ],
                ),
                const SizedBox(height: NowPlayingTokens.heroLineGap),
                title,
              ],
            ),
    );
  }
}

/// How wide [text] is set on one line.
double _lineWidth(BuildContext context, String text, TextStyle style) {
  final painter = TextPainter(
    text: TextSpan(text: text, style: DefaultTextStyle.of(context).style.merge(style)),
    textDirection: Directionality.of(context),
    textScaler: MediaQuery.textScalerOf(context),
    maxLines: 1,
  )..layout();
  final width = painter.width;
  painter.dispose();
  return width;
}

/// The hero stepping aside (yield 0 → 1): its slot shrinks, the content
/// keeps its own height (clipped) and fades.
class _HeroYield extends StatelessWidget {
  const _HeroYield({required this.heroYield, required this.height, required this.child});

  final Animation<double> heroYield;
  final double height;
  final Widget child;

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: heroYield,
    child: child,
    builder: (context, child) {
      final y = heroYield.value.clamp(0.0, 1.0);
      return IgnorePointer(
        ignoring: y > 0.5,
        child: ClipRect(
          child: OverflowBox(
            alignment: Alignment.topCenter,
            minHeight: height,
            maxHeight: height,
            child: Opacity(opacity: 1 - y, child: child),
          ),
        ),
      );
    },
  );
}

/// The detail pager's three pages side by side (Android HorizontalPager over
/// Lyrics | About | Note), translated by the shared [page] progress; a
/// horizontal swipe drags it 1:1 and settles with its velocity. The
/// off-screen pages take no input.
class _PagerSurface extends StatelessWidget {
  const _PagerSurface({
    required this.page,
    required this.swipe,
    required this.onDrag,
    required this.onDragEnd,
    required this.lyrics,
    required this.about,
    required this.note,
    this.onTap,
  });

  final Animation<double> page;
  final bool swipe;
  final void Function(double dx, double width) onDrag;
  final void Function(double velocity, double width) onDragEnd;
  final Widget lyrics;
  final Widget about;
  final Widget note;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = constraints.maxWidth;
        return GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: onTap,
          onHorizontalDragUpdate: swipe ? (d) => onDrag(d.delta.dx, width) : null,
          onHorizontalDragEnd: swipe ? (d) => onDragEnd(d.velocity.pixelsPerSecond.dx, width) : null,
          onHorizontalDragCancel: swipe ? () => onDragEnd(0, width) : null,
          child: ClipRect(
            child: AnimatedBuilder(
              animation: page,
              builder: (context, _) => Stack(
                fit: StackFit.expand,
                children: _pagedChildren(page.value.clamp(0.0, _lastPage), width, [lyrics, about, note]),
              ),
            ),
          ),
        );
      },
    );
  }
}

/// The credits the playing song's lyrics carry (NowPlayingUiState.lyricCredits).
final _lyricCreditsProvider = Provider.autoDispose<LyricCredits?>(
  (ref) => ref.watch(nowPlayingViewModelProvider.select((s) => s is NowPlayingContent ? s.lyricCredits : null)),
);

/// The playing song's About in the resting window (SongInfoDisplay): read-only;
/// a tap falls through to the pager, which expands About.
class _AboutCompactPage extends ConsumerWidget {
  const _AboutCompactPage({required this.controller, required this.track, this.pullDown});

  final NowPlayingOverlayController controller;
  final Track track;

  /// A pull past the list's top closes the player (the phone's resting column only).
  final PullDownHandoff? pullDown;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final about = ref.watch(nowPlayingAboutProvider.select((a) => a.about));
    final credits = ref.watch(_lyricCreditsProvider);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: NowPlayingTokens.columnPadding),
      child: SongInfoDisplay(
        state: about,
        onRetry: ref.read(nowPlayingAboutProvider.notifier).retry,
        onOpenSettings: () => _leaveTo(controller, openSettings),
        credits: credits,
        facts: AboutSourceFacts.of(track),
        songKey: '${track.title ?? ''}\u0000${track.artist ?? ''}\u0000${track.album ?? ''}',
        pullDown: pullDown,
      ),
    );
  }
}

/// The playing song's About, expanded (AboutFullscreenPane), with the rows'
/// long-press sheet: Manage in Scrapbook (the album's page 2, on that row's
/// editor) and Regenerate (with Undo on the snackbar).
class _AboutFullPage extends ConsumerWidget {
  const _AboutFullPage({required this.controller, required this.track, this.inset = NowPlayingTokens.columnPadding});

  final NowPlayingOverlayController controller;
  final Track track;

  /// The page's side inset (the dense two columns: 16).
  final double inset;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final about = ref.watch(nowPlayingAboutProvider);
    final vm = ref.read(nowPlayingAboutProvider.notifier);
    final strings = NowPlayingStrings.of(context);
    final say = ref.read(playbackControllerProvider.notifier).showMessage;
    return Padding(
      padding: EdgeInsets.symmetric(horizontal: inset),
      child: AboutPane(
        state: about.about,
        onRetry: vm.retry,
        onOpenSettings: () => _leaveTo(controller, openSettings),
        credits: ref.watch(_lyricCreditsProvider),
        facts: AboutSourceFacts.of(track),
        links: aboutLinks(track.title ?? '', track.artist, Localizations.localeOf(context).languageCode),
        onOpenLink: (link) => unawaited(ref.read(urlOpenerProvider).open(Uri.parse(link.url))),
        actions: AboutEntryActions(
          regenerating: about.regenerating,
          canManage: () => track.albumId != null,
          onManage: (entry) {
            // Only the playing song's own row: one picked just before the song moved on stays put.
            final albumId = track.albumId;
            if (albumId == null || !(about.song?.owns(entry) ?? false)) return;
            ref.read(scrapbookFocusRequestProvider.notifier).request(track.id, edit: entry.ref);
            _leaveTo(controller, (nav) => DetailRoutes.openAlbum(nav, albumId));
          },
          onRegenerate: (entry) async {
            final ai = AiServiceScope.read(context);
            final outcome = await vm.regenerate(entry);
            switch (outcome) {
              case AboutRegenerated():
                say(
                  strings.aboutRegenerated,
                  actionLabel: strings.aboutUndo,
                  long: true,
                  onAction: () => unawaited(vm.undoRegenerate(outcome)),
                );
              case AboutRegenerateNothing():
                say(strings.aiNothingNew(ai));
              case AboutRegenerateKeyMissing():
                say(strings.aiKeyMissing(ai));
              case AboutRegenerateFailed():
                say(strings.aiFailed(ai));
              case null:
                break;
            }
          },
        ),
      ),
    );
  }
}

/// The Ask bar bound to the playing song's About; its @ attaches the song's lyrics (marking the line playing
/// when the question is sent) and the listener's notes on it (YOI-94).
class _AskAccessory extends ConsumerWidget {
  const _AskAccessory({required this.notes, required this.clock, this.focusedHeight});

  /// The open card's height at most (the two columns); null: the full card.
  final double? focusedHeight;

  /// The song's notes, for the @ button.
  final NowPlayingNotes notes;

  /// The playhead, read when the question is sent.
  final PlayheadClock clock;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final about = ref.watch(nowPlayingAboutProvider);
    final vm = ref.read(nowPlayingAboutProvider.notifier);
    final lyrics = ref.watch(
      nowPlayingViewModelProvider.select(
        (np) => np is NowPlayingContent && np.lyrics is LyricsReady
            ? (np.lyrics as LyricsReady).sheet.rows
            : const <LyricRow>[],
      ),
    );
    return ListenableBuilder(
      listenable: notes,
      builder: (context, _) => AskGeminiBar(
        state: about.ask,
        onSubmit: (question, attached) => vm.ask(
          question,
          context: askContextOf(attached, lyrics: lyrics, notes: notes.notes, positionMs: clock.positionMs()),
        ),
        onFocus: vm.onAskFocused,
        onCollapse: vm.onAskCollapse,
        onDismissError: vm.dismissAskError,
        asked: askedQuestions(about.about),
        focusedHeight: focusedHeight,
        attachable: askAttachable(lyrics: lyrics, notes: notes.notes),
      ),
    );
  }
}

class _PagerPage extends StatelessWidget {
  const _PagerPage({required this.index, required this.position, required this.width, required this.child});

  final int index;
  final double position;
  final double width;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final leap = _PageLeapScope.of(context);
    final double away;
    if (leap == null) {
      away = index - position;
    } else if (index != leap.from && index != leap.to) {
      away = 1;
    } else {
      final span = leap.to - leap.from;
      final t = ((position - leap.from) / span).clamp(0.0, 1.0);
      away = (index == leap.from ? -t : 1 - t) * span.sign;
    }
    return Offstage(
      offstage: away.abs() >= 0.999,
      child: IgnorePointer(
        ignoring: away.abs() > 0.5,
        child: ExcludeSemantics(
          excluding: away.abs() > 0.5,
          child: Transform.translate(offset: Offset(away * width, 0), child: child),
        ),
      ),
    );
  }
}

/// The accessory row: Queue and Write at rest; in Expanded the page's tools,
/// paged with the detail pager — the lyric tools under Lyrics (at every size),
/// the Ask bar under About, the write bar under Note.
class _Accessory extends StatelessWidget {
  const _Accessory({
    required this.controller,
    required this.compact,
    required this.retreat,
    required this.onSkip,
    required this.page,
    required this.notes,
    required this.clock,
    required this.onWrite,
    required this.onBarHeight,
  });

  final NowPlayingOverlayController controller;
  final Animation<double> compact;

  /// Focus: the pills step away (fade and sink).
  final Animation<double> retreat;

  final ValueChanged<int> onSkip;
  final Animation<double> page;
  final NowPlayingNotes notes;
  final PlayheadClock clock;
  final VoidCallback onWrite;
  final ValueChanged<double> onBarHeight;

  @override
  Widget build(BuildContext context) {
    final expanded = controller.stage == NowPlayingStage.expanded;
    final rest = controller.stage == NowPlayingStage.compact;
    final pillSlot = NowPlayingTokens.pillHeight + NowPlayingTokens.accessoryAirMin;
    return Stack(
      children: [
        // Focus shrinks the slot under the pills: they keep their place and sink away.
        LayoutBuilder(
          builder: (context, constraints) => OverflowBox(
            alignment: Alignment.topCenter,
            minHeight: 0,
            maxHeight: math.max(constraints.maxHeight, pillSlot),
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: NowPlayingTokens.columnPadding),
              child: Align(
                alignment: AlignmentDirectional.bottomStart,
                child: IgnorePointer(
                  ignoring: !rest,
                  child: FadeTransition(
                    opacity: _Derived([compact, retreat], () => (compact.value * (1 - retreat.value)).clamp(0.0, 1.0)),
                    child: AnimatedBuilder(
                      animation: retreat,
                      builder: (context, child) => Transform.translate(
                        offset: Offset(0, NowPlayingFocusTokens.pillRetreatDrop * retreat.value.clamp(0.0, 1.0)),
                        child: child,
                      ),
                      child: _PillsRow(onSkip: onSkip, onWrite: onWrite),
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
        if (expanded || controller.detail.value > 0.01)
          Positioned.fill(
            child: IgnorePointer(
              ignoring: !expanded,
              child: FadeTransition(
                opacity: _Mapped(compact, (c) => (1 - c).clamp(0.0, 1.0)),
                child: LayoutBuilder(
                  builder: (context, constraints) => AnimatedBuilder(
                    animation: page,
                    builder: (context, _) => ClipRect(
                      child: Stack(
                        fit: StackFit.expand,
                        children: _pagedChildren(page.value.clamp(0.0, _lastPage), constraints.maxWidth, [
                          Padding(
                            padding: const EdgeInsets.symmetric(horizontal: NowPlayingTokens.columnPadding),
                            child: Align(alignment: AlignmentDirectional.bottomStart, child: const LyricToolsBar()),
                          ),
                          Padding(
                            padding: const EdgeInsets.symmetric(horizontal: NowPlayingTokens.columnPadding),
                            child: Align(
                              alignment: AlignmentDirectional.bottomStart,
                              child: _AskAccessory(notes: notes, clock: clock),
                            ),
                          ),
                          Padding(
                            padding: const EdgeInsets.fromLTRB(
                              NowPlayingTokens.columnPadding,
                              NowPlayingNoteTokens.barTopGap,
                              NowPlayingTokens.columnPadding,
                              0,
                            ),
                            child: NoteWriteBar(notes: notes, clock: clock, onNaturalHeight: onBarHeight),
                          ),
                        ]),
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ),
      ],
    );
  }
}

/// The Write pill beside Devices (Android BottomPills' Write): primary like
/// its neighbours (PillButton), the note glyph; opens the Note page expanded
/// with the keyboard. Folds to its icon with the rest of the row ([showLabel]).
class NowPlayingWritePill extends StatelessWidget {
  const NowPlayingWritePill({
    super.key,
    required this.onTap,
    this.showLabel = true,
    this.labelOnPress = false,
    this.pressWiden = true,
    this.onPressedChanged,
  });

  final VoidCallback onTap;
  final bool showLabel;
  final bool labelOnPress;
  final bool pressWiden;
  final ValueChanged<bool>? onPressedChanged;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final pill = NowPlayingPillButton(
      key: const ValueKey('np-pill-write'),
      icon: YoinSymbols.note,
      label: NowPlayingStrings.of(context).pillWrite,
      onTap: onTap,
      background: colors.primary,
      foreground: colors.onPrimary,
      showLabel: showLabel,
      labelOnPress: labelOnPress,
      pressWiden: pressWiden,
      onPressedChanged: onPressedChanged,
    );
    // A saved note's ink rises from here (ActionGlow.kt GlowAnchor.Write).
    final signal = NowPlayingSignalScope.maybeOf(context);
    return signal == null ? pill : ReportBounds(probe: signal.anchorProbe(GlowAnchor.write), child: pill);
  }
}

/// Queue, Devices and Write (Android BottomPills; no Devices for an Apple
/// Music song, [devicesShownFor]). Measure first, never drop: the
/// row folds to icon-only pills when the labels don't fit its width, and a
/// pressed pill still opens its label when there is room for it. While one
/// pill is pressed in a labelled row it widens and the others fold their
/// labels, so the row keeps its width.
class _PillsRow extends ConsumerStatefulWidget {
  const _PillsRow({required this.onSkip, required this.onWrite});

  final ValueChanged<int> onSkip;
  final VoidCallback onWrite;

  @override
  ConsumerState<_PillsRow> createState() => _PillsRowState();
}

class _PillsRowState extends ConsumerState<_PillsRow> {
  /// The pill under the finger (0 Queue, 1 Devices, 2 Write), or null.
  int? _pressed;

  ValueChanged<bool> _pressOf(int pill) => (down) {
    final next = down ? pill : (_pressed == pill ? null : _pressed);
    if (next != _pressed && mounted) setState(() => _pressed = next);
  };

  @override
  Widget build(BuildContext context) {
    final onSkip = widget.onSkip;
    final onWrite = widget.onWrite;
    final colors = Theme.of(context).colorScheme;
    final strings = NowPlayingStrings.of(context);
    final devicesLabel = DevicesStrings.of(context).pillDevices;
    final showDevices = devicesShownFor(ref.watch(playbackControllerProvider.select((s) => s.current?.id.provider)));
    void openDevices() => showDevicesSheet(context);
    return LayoutBuilder(
      builder: (context, constraints) {
        final layout = bottomPillsLayout(
          maxWidth: constraints.maxWidth,
          labelWidths: [
            for (final label in [strings.pillQueue, if (showDevices) devicesLabel, strings.pillWrite])
              pillLabelWidth(context, label),
          ],
        );
        bool pressOpens(String label) => !layout.labelled && layout.fitsPressedLabel(pillLabelWidth(context, label));
        // Android labelVisible: a labelled row shows every label until one pill is pressed.
        bool labelShown(int pill) => layout.labelled && (_pressed == null || _pressed == pill);
        // While the column's width animates (a panel going full) the labels fold a few frames
        // behind it: let the row run past the edge then instead of failing the layout.
        return OverflowBox(
          alignment: AlignmentDirectional.bottomStart,
          maxWidth: double.infinity,
          fit: OverflowBoxFit.deferToChild,
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              NowPlayingPillButton(
                key: const ValueKey('np-pill-queue'),
                icon: YoinSymbols.queue,
                label: strings.pillQueue,
                onTap: () {
                  YoinHaptics.contextClick();
                  showQueueSheet(context, onSkip: onSkip);
                },
                background: colors.primary,
                foreground: colors.onPrimary,
                showLabel: labelShown(0),
                labelOnPress: pressOpens(strings.pillQueue),
                pressWiden: layout.labelled,
                onPressedChanged: _pressOf(0),
              ),
              if (showDevices) ...[
                const SizedBox(width: NowPlayingTokens.pillGap),
                NowPlayingDevicesPill(
                  label: devicesLabel,
                  onTap: openDevices,
                  showLabel: labelShown(1),
                  labelOnPress: pressOpens(devicesLabel),
                  pressWiden: layout.labelled,
                  onPressedChanged: _pressOf(1),
                ),
              ],
              const SizedBox(width: NowPlayingTokens.pillGap),
              NowPlayingWritePill(
                onTap: () {
                  YoinHaptics.contextClick();
                  onWrite();
                },
                showLabel: labelShown(2),
                labelOnPress: pressOpens(strings.pillWrite),
                pressWiden: layout.labelled,
                onPressedChanged: _pressOf(2),
              ),
            ],
          ),
        );
      },
    );
  }
}

/// The top bar's Devices button (TopBarActionIcons' Devices); none for an Apple Music song ([devicesShownFor]).
class _TopBarDevices extends ConsumerWidget {
  const _TopBarDevices();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final provider = ref.watch(playbackControllerProvider.select((s) => s.current?.id.provider));
    if (!devicesShownFor(provider)) return const SizedBox.shrink();
    return IconButton(
      key: const ValueKey('np-topbar-devices'),
      tooltip: DevicesStrings.of(context).pillDevices,
      onPressed: () {
        YoinHaptics.contextClick();
        showDevicesSheet(context);
      },
      icon: Icon(YoinSymbols.devices, color: Theme.of(context).colorScheme.onSurfaceVariant),
    );
  }
}

/// Wide Full: the two-column player (TabletNP / WidePlayingContent, rest
/// pose). Left, passive: the cover with the rating column at its end, the
/// transport under them, the title set at the bottom. Right, always
/// expanded: the text tabs, the Lyrics | Note pager, the page's tools. The
/// top bar spans both; Queue and Write ride it as icons beside the panel
/// toggle (owner 2026-11-06). No Expanded substate and no drag-dismiss: the
/// chevron closes, back steps to the panel.
class _DualPane extends ConsumerWidget {
  const _DualPane({
    required this.atEase,
    required this.onOfferFocus,
    required this.state,
    required this.controller,
    required this.insets,
    required this.metrics,
    required this.pressed,
    required this.autoFollow,
    required this.notes,
    required this.page,
    required this.pageTarget,
    required this.onSelectPage,
    required this.onPageDrag,
    required this.onPageDragEnd,
    required this.onWrite,
    required this.onBarHeight,
    required this.barHeight,
    required this.askSlot,
    required this.linePresence,
  });

  /// 1 while the song has timed lines, 0 without.
  final Animation<double> linePresence;
  final Animation<double> barHeight;

  /// The focused Ask bar's slot (0 at rest).
  final Animation<double> askSlot;

  /// Focus at ease as shown (the transport's buttons step away).
  final Animation<double> atEase;

  /// Tells the controller whether this body's cover can focus.
  final ValueChanged<bool> onOfferFocus;
  final NowPlayingContent state;
  final NowPlayingOverlayController controller;
  final EdgeInsets insets;
  final StageMetrics metrics;
  final ValueNotifier<TransportKey> pressed;
  final ValueNotifier<bool> autoFollow;
  final NowPlayingNotes notes;
  final Animation<double> page;
  final NowPlayingDetailPage pageTarget;
  final void Function(NowPlayingDetailPage page) onSelectPage;
  final void Function(double dx, double width) onPageDrag;
  final void Function(double velocity, double width) onPageDragEnd;
  final VoidCallback onWrite;
  final ValueChanged<double> onBarHeight;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final vm = ref.read(nowPlayingViewModelProvider.notifier);
    final clock = ref.watch(playheadClockProvider);
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final strings = NowPlayingStrings.of(context);
    final track = state.track;
    final ink = FocusInkScope.maybeOf(context)!;
    return Padding(
      padding: EdgeInsets.only(
        left: insets.left + DualPaneTokens.framePadding,
        right: insets.right + DualPaneTokens.framePadding,
      ),
      child: LayoutBuilder(
        builder: (context, constraints) {
          final budget = resolveDualPaneBudget(
            rowWidth: constraints.maxWidth,
            contentHeight: constraints.maxHeight - insets.top,
            metrics: metrics,
            navBottom: insets.bottom,
          );
          onOfferFocus(budget.focusCover != null);
          final plan = focusDualPlan(
            window: Size(
              constraints.maxWidth + insets.horizontal + 2 * DualPaneTokens.framePadding,
              constraints.maxHeight,
            ),
            insets: insets,
            budget: budget,
            metrics: metrics,
            titleInk: measureFocusTitleInk(
              context,
              title: track.title ?? '',
              titleStyle: text.headlineMedium!,
              artist: track.artist ?? '',
              artistStyle: text.titleMedium!,
            ),
          );
          final solo = plan.solo!;
          ink.plan = plan;
          // Focus shows the lyrics, as in the single column.
          void toggleFocus() {
            if (controller.stage != NowPlayingStage.immersive) onSelectPage(NowPlayingDetailPage.lyrics);
            controller.toggleFocus();
          }

          final inFocus = controller.stage == NowPlayingStage.immersive;
          final restStage = controller.stage == NowPlayingStage.compact;
          final titleInBar = budget.titleForm == DualPaneTitleForm.topBar;
          void openAlbum() {
            final id = track.albumId;
            if (id != null) _leaveTo(controller, (nav) => DetailRoutes.openAlbum(nav, id));
          }

          void openArtist() {
            final id = track.artistId;
            if (id != null) _leaveTo(controller, (nav) => DetailRoutes.openArtist(nav, id, name: track.artist));
          }

          final spineRoom = budget.slot - budget.cover - DualPaneTokens.ratingColumn;
          final spine = _BesideCoverSpine.of(state: state, length: budget.cover, room: spineRoom);

          return Padding(
            padding: EdgeInsets.only(top: insets.top + budget.frameTop, bottom: budget.frameBottom),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                SizedBox(
                  height: DualPaneTokens.topBarHeight,
                  // A short window keeps its bar in focus: it carries the title.
                  child: _Retreat(
                    progress: titleInBar ? const AlwaysStoppedAnimation(0) : ink.chromeOf,
                    shift: const Offset(0, -NowPlayingFocusTokens.retreatLift),
                    child: Row(
                    children: [
                      Expanded(
                        child: _TopBar(
                          controller: controller,
                          context0: state.context,
                          onContextTap: _contextTarget(state.context, controller),
                          onClose: controller.close,
                          subline: titleInBar ? '${track.title ?? ''} - ${track.artist ?? ''}' : null,
                          trailing: [
                            IconButton(
                              tooltip: strings.queueTitle,
                              onPressed: () {
                                YoinHaptics.contextClick();
                                showQueueSheet(context, onSkip: vm.skipTo);
                              },
                              icon: Icon(YoinSymbols.queue, color: colors.onSurfaceVariant),
                            ),
                            const _TopBarDevices(),
                            IconButton(
                              tooltip: strings.pillWrite,
                              onPressed: () {
                                YoinHaptics.contextClick();
                                onWrite();
                              },
                              icon: Icon(YoinSymbols.editNote, color: colors.onSurfaceVariant),
                            ),
                            const SizedBox(width: 8),
                          ],
                        ),
                      ),
                    ],
                  ),
                  ),
                ),
                SizedBox(height: budget.barGap),
                Expanded(
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      // LEFT — passive; focus grows the cover into the stack (TabletNP focus).
                      AnimatedBuilder(
                        animation: Listenable.merge([ink.pose, ink.stage, linePresence]),
                        builder: (context, _) {
                          final f = budget.focusCover == null ? 0.0 : ink.pose.value.clamp(0.0, 1.0);
                          // Without lyrics the title and the keys stand in one column beside the cover.
                          final centred = (1 - linePresence.value.clamp(0.0, 1.0)) * ink.inkPose;
                          Widget inColumn(double width, Widget child) => _InSolo(
                            solo: solo,
                            centred: centred,
                                            width: width,
                            child: child,
                          );
                          final slot = lerpDouble(budget.slot, budget.focusSlot, f)!;
                          // (the stage draws it in its place without lyrics; the app's, unseen there, gives the facts over
                          // the title their room)
                          final cover =
                              lerpDouble(budget.cover, budget.focusCover ?? budget.cover, f)! -
                              focusSoloAboutHeight * centred;
                          // (the row's room for it follows, so the keys beyond the stack still take their taps)
                          final room = math.min(
                            math.max(slot, solo.columnWidth),
                            math.max(
                              slot,
                              constraints.maxWidth - DualPaneTokens.columnGap - DualPaneTokens.rightColumnMin,
                            ),
                          );
                          return SizedBox(
                            width: lerpDouble(slot, room, centred),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                SizedBox(
                                  height: cover,
                                  child: Row(
                                    children: [
                                      FlightSlot(
                                        element: FlightElement.cover,
                                        pill: false,
                                        child: SizedBox.square(
                                          dimension: cover,
                                          child: _StageCover(
                                            state: state,
                                            detail: const AlwaysStoppedAnimation(0),
                                            requestEdge: math.max(budget.cover, budget.focusCover ?? 0),
                                            onTap: budget.focusCover != null || inFocus ? toggleFocus : null,
                                            onLongPress: () => _coverMenu(context, controller, state.track),
                                          ),
                                        ),
                                      ),
                                      _BesideCoverSpine(
                                        length: budget.cover,
                                        room: spineRoom,
                                        away: f,
                                        spine: spine,
                                      ),
                                      // The rating column retreats in focus (its slot closes, it fades).
                                      SizedBox(
                                        width: DualPaneTokens.ratingSide * (1 - f),
                                        child: ClipRect(
                                          child: OverflowBox(
                                            alignment: AlignmentDirectional.centerEnd,
                                            minWidth: DualPaneTokens.ratingSide,
                                            maxWidth: DualPaneTokens.ratingSide,
                                            child: IgnorePointer(
                                              ignoring: !restStage,
                                              child: Opacity(
                                                opacity: (1 - f).clamp(0.0, 1.0),
                                                child: Row(
                                                  children: [
                                                    const SizedBox(
                                                      width: DualPaneTokens.ratingSide - DualPaneTokens.ratingColumn,
                                                    ),
                                                    SizedBox(
                                                      width: DualPaneTokens.ratingColumn,
                                                      child: RatingColumn(
                                                        rating: state.rating,
                                                        songKey: state.songKey,
                                                        starred: state.isStarred,
                                                        canFavorite: state.canFavorite,
                                                        onCommit: vm.commitRating,
                                                        onClear: () => _clearRatingWithUndo(context, ref, vm),
                                                        onToggleFavorite: vm.toggleFavorite,
                                                      ),
                                                    ),
                                                  ],
                                                ),
                                              ),
                                            ),
                                          ),
                                        ),
                                      ),
                                    ],
                                  ),
                                ),
                                SizedBox(
                                  height: lerpDouble(budget.coverToTransport, DualPaneTokens.coverToTransportMin, f),
                                ),
                                // The transport stays under the cover and the title sinks to the bottom; without lyrics
                                // the keys come down to the title, over the song's facts.
                                Expanded(
                                  child: Align(
                                    alignment: Alignment(-1, -1 + 2 * centred),
                                    child: inColumn(
                                      slot,
                                      // The transport pads itself by the column padding: let it
                                      // overhang so its controls span exactly the stack.
                                      SizedBox(
                                        height: dualPaneTransportHeight(metrics),
                                        child: LayoutBuilder(
                                          builder: (context, stack) => OverflowBox(
                                            alignment: Alignment.topCenter,
                                            minWidth: stack.maxWidth + 2 * NowPlayingTokens.columnPadding,
                                            maxWidth: stack.maxWidth + 2 * NowPlayingTokens.columnPadding,
                                            child: FocusInkControls(
                                              away: atEase,
                                              child: TransportControls(
                                                noteAnchorsMs: [for (final n in notes.notes) ?n.positionMs],
                                                isPlaying: state.isPlaying,
                                                isWavePlaying: state.isWavePlaying,
                                                playMode: state.playMode,
                                                clock: clock,
                                                durationMs: state.durationMs,
                                                labelsUnder: !NowPlayingChrome.timeLabelsBeside(twoColumns: true),
                                                waveVisible: true,
                                                onPlayPause: vm.togglePlayPause,
                                                onNext: vm.next,
                                                onPrevious: vm.previous,
                                                onSetPlayMode: vm.setPlayMode,
                                                showPlayModeSplitOnFullCycle: ref.watch(playModeSplitHintProvider),
                                                onShowedPlayModeSplit: ref
                                                    .read(playModeSplitHintProvider.notifier)
                                                    .markShown,
                                                onSeek: _barSeek(context, vm),
                                                pressed: pressed,
                                              ),
                                            ),
                                          ),
                                        ),
                                      ),
                                    ),
                                  ),
                                ),
                                SizedBox(height: focusSoloAboutHeight * centred),
                                if (!titleInBar) ...[
                                  SizedBox(height: budget.transportToTitle),
                                  inColumn(
                                    slot,
                                    FocusInkTint(
                                      child: _DualTitle(
                                        track: track,
                                        twoLines: budget.titleForm == DualPaneTitleForm.twoLines,
                                        onTitleTap: track.albumId == null ? null : openAlbum,
                                        onArtistTap: track.artistId == null ? null : openArtist,
                                      ),
                                    ),
                                  ),
                                ],
                              ],
                            ),
                          );
                        },
                      ),
                      const SizedBox(width: DualPaneTokens.columnGap),
                      // RIGHT — always expanded: tabs, pager, the page's tools.
                      Expanded(
                        // Idle tools close their slot and the lyric lines sink into it: once they are gone,
                        // the first tap where they stood only wakes them (it never seeks; Android PR #334).
                        child: LyricToolsWakeGuard(
                          enabled: pageTarget == NowPlayingDetailPage.lyrics && !inFocus,
                          band: DualPaneTokens.accessoryHeight + insets.bottom,
                          child: LayoutBuilder(
                            builder: (context, column) => Column(
                              crossAxisAlignment: CrossAxisAlignment.stretch,
                              children: [
                                SizedBox(
                                  height: NowPlayingTokens.tabRowNominal,
                                  child: _Retreat(
                                    progress: ink.chromeOf,
                                    child: StageTabs(
                                      selected: pageTarget,
                                      detail: const AlwaysStoppedAnimation(0),
                                      onSelect: onSelectPage,
                                    ),
                                  ),
                                ),
                                const SizedBox(height: DualPaneTokens.rightGap),
                                Expanded(
                                  child: FocusInkOwned(
                                    of: FocusInkOwned.lyrics,
                                    child: _PagerSurface(
                                    page: page,
                                    swipe: !inFocus,
                                    onDrag: onPageDrag,
                                    onDragEnd: onPageDragEnd,
                                    lyrics: Padding(
                                      padding: const EdgeInsets.symmetric(horizontal: NowPlayingTokens.columnPadding),
                                      // The lyrics stay beside a focused cover and lead there too
                                      // (WidePlayingContent), printing through focus's dots.
                                      child: LyricsSurfaceReporter(
                                        primary: pageTarget == NowPlayingDetailPage.lyrics,
                                        landingFromTop: NowPlayingEffectTokens.lyricsPageLandingFromTop,
                                        clipLight: true,
                                        child: LyricHalftoneScope(
                                          focus: budget.focusCover != null
                                              ? ink.fieldOf
                                              : const AlwaysStoppedAnimation<double>(0),
                                          child: LyricsView(
                                            mode: LyricsListMode.full,
                                            showTranslation: state.showTranslation,
                                            lyrics: state.lyrics,
                                            songKey: state.songKey,
                                            clock: clock,
                                            onSeek: _lineSeek(context, vm),
                                            title: state.track.title,
                                            artist: state.track.artist,
                                            autoFollow: autoFollow,
                                            upNext: state.upNext,
                                            durationMs: state.durationMs,
                                            windowTop:
                                                insets.top +
                                                budget.frameTop +
                                                DualPaneTokens.topBarHeight +
                                                budget.barGap +
                                                NowPlayingTokens.tabRowNominal +
                                                DualPaneTokens.rightGap,
                                          ),
                                        ),
                                      ),
                                    ),
                                    about: _AboutFullPage(controller: controller, track: track),
                                    note: NotePage(notes: notes, clock: clock),
                                  ),
                                  ),
                                ),
                                const SizedBox(height: DualPaneTokens.rightGap),
                                _DualTools(
                                  page: page,
                                  notes: notes,
                                  clock: clock,
                                  onBarHeight: onBarHeight,
                                  barHeight: barHeight,
                                  askSlot: askSlot,
                                  bottom: insets.bottom,
                                  // The open Ask card grows upward, never past the tabs (never from the top bar).
                                  askCap:
                                      (column.maxHeight -
                                              NowPlayingTokens.tabRowNominal -
                                              DualPaneTokens.rightGap * 2 -
                                              insets.bottom -
                                              _askFocusedSlack)
                                          .clamp(0.0, NowPlayingAboutTokens.askFocusedHeight),
                                  focus: budget.focusCover != null
                                      ? ink.poseOf
                                      : const AlwaysStoppedAnimation<double>(0),
                                ),
                              ],
                            ),
                          ),
                        ),
                      ),
                    ],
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

/// [child] on its way into the one column Focus has without lyrics (FocusSolo): it takes the
/// column's width.
class _InSolo extends StatelessWidget {
  const _InSolo({
    required this.solo,
    required this.centred,
    required this.width,
    required this.child,
  });
  final FocusSolo solo;
  final double centred;
  final double width;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      width: width,
      child: OverflowBox(
        alignment: Alignment.topLeft,
        minWidth: 0,
        maxWidth: double.infinity,
        fit: OverflowBoxFit.deferToChild,
        child: SizedBox(width: lerpDouble(width, solo.columnWidth, solo.moved(centred)), child: child),
      ),
    );
  }
}

/// The two columns' title: the artist (with the format tags) over the title, in the colours around it.
class _DualTitle extends StatelessWidget {
  const _DualTitle({required this.track, required this.twoLines, this.onTitleTap, this.onArtistTap});
  final Track track;
  final bool twoLines;
  final VoidCallback? onTitleTap;
  final VoidCallback? onArtistTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final title = text.headlineMedium!.copyWith(color: colors.onSurface);
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Flexible(
              child: GestureDetector(
                onTap: onArtistTap,
                child: Text(
                  track.artist ?? '',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: text.titleMedium!.copyWith(color: colors.onSurfaceVariant),
                ),
              ),
            ),
            const NowPlayingFormatTags(),
          ],
        ),
        const SizedBox(height: DualPaneTokens.titleLineGap),
        GestureDetector(
          onTap: onTitleTap,
          // The "E" after the title in either form (hero size, PR #343).
          child: twoLines
              ? ExplicitTitle(
                  text: track.title ?? '',
                  explicit: track.isExplicit,
                  style: text.headlineMedium,
                  maxLines: 2,
                  hero: true,
                  child: Text(track.title ?? '', maxLines: 2, overflow: TextOverflow.ellipsis, style: title),
                )
              : NowPlayingExplicitLine(
                  text: track.title ?? '',
                  style: text.headlineMedium!,
                  explicit: track.isExplicit,
                  child: Marquee(text: track.title ?? '', style: title),
                ),
        ),
      ],
    );
  }
}

/// The right column's foot (the page's action row), paged with the pager: the lyric tools under Lyrics
/// (idle or in focus, they step away and their slot closes — the lyrics grow into it), the Ask bar
/// under About (focused, it grows the slot upward, never past [askCap] — the room between the page's
/// foot and its top row; AskGeminiBar(focusedHeight)), the write bar under Note. The same row in every
/// two-column form (Wide, dense, hinge); dense keys are 48 and its write bar one line.
class _DualTools extends StatelessWidget {
  const _DualTools({
    required this.page,
    required this.notes,
    required this.clock,
    required this.onBarHeight,
    required this.barHeight,
    required this.askSlot,
    required this.bottom,
    this.slot = DualPaneTokens.accessoryHeight,
    this.keySize = LyricToolsMetrics.keySize,
    this.inset = NowPlayingTokens.columnPadding,
    this.askCap,
    this.focus,
    this.inlineWrite = false,
  });

  final Animation<double> barHeight;
  final Animation<double> askSlot;
  final Animation<double> page;
  final NowPlayingNotes notes;
  final PlayheadClock clock;
  final ValueChanged<double> onBarHeight;
  final double bottom;

  /// The row's height at rest, the lyric keys' size, the side inset.
  final double slot;
  final double keySize;
  final double inset;

  /// The open Ask card's height at most (null: the full card).
  final double? askCap;

  /// Focus shown (0 → 1): the lyric tools step away with it.
  final Animation<double>? focus;

  /// The one-line write bar (Save at its end).
  final bool inlineWrite;

  @override
  Widget build(BuildContext context) {
    final focus = this.focus ?? const AlwaysStoppedAnimation<double>(0);
    final cap = askCap;
    final askMax = cap == null ? double.infinity : cap + _askFocusedSlack;
    return Padding(
      padding: EdgeInsets.only(bottom: bottom),
      child: LayoutBuilder(
        builder: (context, constraints) => LyricToolsAwayBuilder(
          builder: (context, away) => AnimatedBuilder(
            animation: Listenable.merge([page, barHeight, askSlot, focus]),
            builder: (context, _) {
              final p = page.value.clamp(0.0, _lastPage);
              final width = constraints.maxWidth;
              final f = focus.value.clamp(0.0, 1.0);
              final gone = math.max(away, f);
              // The open write bar grows the slot on the Note page, the focused Ask bar on About.
              final bar = barHeight.value + NowPlayingNoteTokens.barTopGap;
              final ask = math.min(askSlot.value, askMax);
              final height =
                  slot * (1 - gone * _share(p, NowPlayingDetailPage.lyrics)) +
                  _share(p, NowPlayingDetailPage.note) * math.max(0.0, bar - slot) +
                  _share(p, NowPlayingDetailPage.about) * math.max(0.0, ask - slot);
              return SizedBox(
                height: height,
                child: ClipRect(
                  child: Stack(
                    fit: StackFit.expand,
                    alignment: AlignmentDirectional.bottomStart,
                    children: _pagedChildren(p, width, [
                      Padding(
                        padding: EdgeInsets.symmetric(horizontal: inset),
                        child: Align(
                          alignment: AlignmentDirectional.bottomStart,
                          child: IgnorePointer(
                            ignoring: f > 0.5,
                            child: Opacity(
                              opacity: (1 - f).clamp(0.0, 1.0),
                              child: LyricToolsBar(iconSize: keySize),
                            ),
                          ),
                        ),
                      ),
                      Padding(
                        padding: EdgeInsets.symmetric(horizontal: inset),
                        child: Align(
                          alignment: AlignmentDirectional.bottomStart,
                          child: _AskAccessory(notes: notes, clock: clock, focusedHeight: cap),
                        ),
                      ),
                      Padding(
                        padding: EdgeInsets.symmetric(horizontal: inset),
                        child: Align(
                          alignment: AlignmentDirectional.bottomStart,
                          child: NoteWriteBar(
                            notes: notes,
                            clock: clock,
                            onNaturalHeight: onBarHeight,
                            inline: inlineWrite,
                          ),
                        ),
                      ),
                    ]),
                  ),
                ),
              );
            },
          ),
        ),
      ),
    );
  }
}

/// Clears the playing song's rating back to "not rated" and offers Undo on the snackbar
/// (Android NowPlayingOverlayHost `ratingCleared`).
Future<void> _clearRatingWithUndo(BuildContext context, WidgetRef ref, NowPlayingViewModel vm) async {
  final strings = NowPlayingStrings.of(context);
  final playback = ref.read(playbackControllerProvider.notifier);
  final cleared = await vm.clearRating();
  if (cleared == null) return;
  playback.showMessage(
    strings.ratingCleared,
    actionLabel: strings.noteUndo,
    long: true,
    onAction: () => unawaited(vm.restoreRating(cleared.trackId, cleared.previous)),
  );
}

/// Nothing playing (IdleContent): the Note page's stroke doodle over the line,
/// where the player has room for it.
class _IdleContent extends StatelessWidget {
  const _IdleContent({required this.label});

  final String label;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return LayoutBuilder(
      builder: (context, constraints) {
        final size = doodleSize(
          constraints.maxWidth - 2 * DoodleTokens.linePaddingH,
          constraints.maxHeight,
          reserve: DoodleTokens.oneLineReserve,
        );
        return Center(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              if (size != null) ...[
                SizedBox.fromSize(
                  size: size,
                  child: const NoteEmptyDoodle(doodle: NoteDoodle.stroke),
                ),
                const SizedBox(height: DoodleTokens.gap),
              ],
              Text(label, style: theme.textTheme.titleMedium!.copyWith(color: theme.colorScheme.onSurfaceVariant)),
            ],
          ),
        );
      },
    );
  }
}
