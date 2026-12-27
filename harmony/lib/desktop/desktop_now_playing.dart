import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show lerpDouble;

import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../app/providers.dart';
import '../data/memory/memory_store.dart';
import '../detail/detail_routes.dart';
import '../detail/scrapbook_focus.dart';
import '../nowplaying/about_logic.dart';
import '../nowplaying/about_view_model.dart';
import '../nowplaying/about_widgets.dart';
import '../nowplaying/focus_ink/focus_ink_host.dart';
import '../nowplaying/lyric_tools.dart';
import '../nowplaying/lyrics_view.dart';
import '../nowplaying/note_controller.dart';
import '../nowplaying/note_logic.dart';
import '../nowplaying/note_page.dart';
import '../nowplaying/note_write_bar.dart';
import '../nowplaying/now_playing_background.dart';
import '../nowplaying/now_playing_view_model.dart';
import '../nowplaying/nowplaying_strings.dart';
import '../nowplaying/playhead_clock.dart';
import '../nowplaying/share_sheet.dart';
import '../nowplaying/stage_tabs.dart';
import '../platform/browser/url_opener.dart';
import '../playback/playback_controller.dart';
import '../playback/playhead.dart';
import '../settings/settings_screen.dart' show openSettings;
import '../shell/shell_state.dart';
import '../theme/motion.dart';
import '../theme/playback_theme.dart';
import '../theme/tokens.dart';
import '../ui/component/ai_service_scope.dart';
import '../ui/component/cover_art.dart';
import '../ui/component/desktop_context_menu.dart' show ContextMenuOrigin;
import '../ui/component/spring_cross_fade.dart';
import 'desktop_focus_ink.dart';
import 'desktop_lyric_tools.dart';
import 'desktop_strings.dart';

/// The panel's notes, the draft and delete-with-undo, held by the shell: closing the panel (the Library asking
/// for its room, Esc) keeps the words being written.
class DesktopPanelNotes {
  DesktopPanelNotes(WidgetRef ref)
    : notes = NowPlayingNotes(
        loadStore: () => ref.read(memoryStoreProvider.future),
        positionMs: () => ref.read(playheadClockProvider).shownPositionMs(),
        nowMs: () => ref.read(playbackClockProvider).wallMs(),
        seekTo: (ms) => ref.read(nowPlayingViewModelProvider.notifier).seekTo(ms),
      );

  final NowPlayingNotes notes;
  MemoryStore? _store;

  /// The account's store as the panel knows it: another one drops the draft (it is never filed under another
  /// account), a change made while the panel was closed too.
  void onStore(AsyncValue<MemoryStore?> next) {
    final store = next.value;
    if (!next.hasValue || identical(store, _store)) return;
    final had = _store != null;
    _store = store;
    if (had) notes.accountChanged();
  }

  void dispose() => notes.dispose();
}

/// The desktop shell's right panel (owner 2026-12-03; Android DesktopNowPlayingPanel): Now Playing's
/// three pages and nothing else. The cover, score, heart, transport and the write row are the bar's;
/// here are Lyrics, About and Note, each the expanded page Now Playing itself shows. The Note page
/// keeps its write bar at the foot; the bar's Note key opens this page with the bar writing
/// ([writeRequest] ticks once per press).
class DesktopNowPlayingPanel extends ConsumerStatefulWidget {
  const DesktopNowPlayingPanel({
    super.key,
    required this.page,
    required this.onPageChange,
    required this.onClose,
    required this.notes,
    required this.lyricTools,
    this.writeRequest = 0,
  });

  final NowPlayingDetailPage page;
  final ValueChanged<NowPlayingDetailPage> onPageChange;
  final VoidCallback onClose;
  final DesktopPanelNotes notes;
  final DesktopLyricSession lyricTools;
  final int writeRequest;

  @override
  ConsumerState<DesktopNowPlayingPanel> createState() => _DesktopNowPlayingPanelState();
}

class _DesktopNowPlayingPanelState extends ConsumerState<DesktopNowPlayingPanel> with TickerProviderStateMixin {
  /// The write bar's height; its slot grows with it.
  late final SpringValue _barHeight;

  void _onBarHeight(double height) {
    if (!mounted) return;
    if (MediaQuery.disableAnimationsOf(context)) {
      _barHeight.snapTo(height);
    } else {
      _barHeight.animateTo(height);
    }
  }

  NowPlayingNotes get _notes => widget.notes.notes;
  MediaIdKey? _scheduled;

  @override
  void initState() {
    super.initState();
    _barHeight = SpringValue(
      vsync: this,
      initial: NowPlayingNoteTokens.barIdleHeight,
      spring: YoinSprings.defaultSpatial,
    );
    widget.notes.onStore(ref.read(memoryStoreProvider));
    if (widget.writeRequest > 0) _write();
    WidgetsBinding.instance.addPostFrameCallback((_) => _opened(widget.page));
  }

  @override
  void didUpdateWidget(DesktopNowPlayingPanel oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.writeRequest != widget.writeRequest && widget.writeRequest > 0) _write();
    // After the build: the first look asks for the song's info, and that publishes at once.
    if (oldWidget.page != widget.page) WidgetsBinding.instance.addPostFrameCallback((_) => _opened(widget.page));
  }

  void _opened(NowPlayingDetailPage page) {
    if (mounted && page == NowPlayingDetailPage.about) ref.read(nowPlayingAboutProvider.notifier).onAboutOpened();
  }

  /// The bar's Note key: the field takes the keyboard once the page is up.
  void _write() {
    _notes.requestWriting();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _notes.takePendingFocus();
    });
  }

  void _syncNotes(NowPlayingUiState state) {
    final track = state is NowPlayingContent ? state.track : null;
    final key = (track?.id, track?.title);
    if (key == _scheduled) return;
    _scheduled = key;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _notes.setCurrent(track == null ? null : NoteTarget.of(track));
    });
  }

  @override
  void dispose() {
    _barHeight.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(nowPlayingViewModelProvider);
    _syncNotes(state);
    ref.listen(memoryStoreProvider, (_, next) => widget.notes.onStore(next));
    final strings = DesktopStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final clock = ref.watch(playheadClockProvider);
    final content = state is NowPlayingContent ? state : null;
    final panel = Padding(
      padding: const EdgeInsetsDirectional.only(
        start: DesktopShellTokens.panelStartPadding,
        end: DesktopShellTokens.gap,
        top: DesktopShellTokens.gap,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SizedBox(
            height: DesktopShellTokens.panelTabRow,
            child: Row(
              children: [
                // Now Playing's text tabs; a narrow panel scales them down rather than cutting them.
                Expanded(
                  child: Align(
                    alignment: AlignmentDirectional.centerStart,
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      alignment: AlignmentDirectional.centerStart,
                      child: NowPlayingTextTabs(selected: widget.page, onSelect: widget.onPageChange),
                    ),
                  ),
                ),
                IconButton(
                  tooltip: strings.close,
                  onPressed: widget.onClose,
                  icon: Icon(YoinSymbols.close, color: colors.onSurfaceVariant),
                ),
              ],
            ),
          ),
          Expanded(
            child: Padding(
              padding: const EdgeInsetsDirectional.only(end: DesktopShellTokens.panelEndInset),
              child: content == null
                  ? const SizedBox.shrink()
                  : SpringCrossFade(
                      childKey: widget.page,
                      child: switch (widget.page) {
                      NowPlayingDetailPage.lyrics => Stack(
                        fit: StackFit.expand,
                        children: [
                          DesktopFollowingLyrics(
                            state: content,
                            clock: clock,
                            tools: widget.lyricTools,
                            titleCard: true,
                            footFade: DesktopLyricToolsMetrics.listFade,
                          ),
                          Align(
                            alignment: Alignment.bottomCenter,
                            child: DesktopPanelLyricTools(session: widget.lyricTools),
                          ),
                        ],
                      ),
                      NowPlayingDetailPage.about => _AboutPage(state: content),
                      NowPlayingDetailPage.note => Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          Expanded(
                            child: NotePage(notes: _notes, clock: clock),
                          ),
                          Padding(
                            padding: const EdgeInsets.only(
                              top: NowPlayingNoteTokens.barTopGap,
                              bottom: DesktopShellTokens.panelBottomPadding,
                            ),
                            // The bar's slot springs to the bar's own height (it grows as it is written in).
                            child: AnimatedBuilder(
                              animation: _barHeight.animation,
                              builder: (context, child) => SizedBox(height: _barHeight.value, child: child),
                              child: NoteWriteBar(notes: _notes, clock: clock, onNaturalHeight: _onBarHeight),
                            ),
                          ),
                        ],
                      ),
                    },),
            ),
          ),
        ],
      ),
    );
    // Share on an About paragraph and on a note, over the whole window as the lyric tools' own.
    return NowPlayingShareScope(open: widget.lyricTools.actions.openShare, child: panel);
  }
}

/// A song's identity and its title, the note bar's key (the song changes, or its title arrives).
typedef MediaIdKey = (Object?, String?);

/// Lyrics that follow the playhead, and pick it up again a few seconds after the reader scrolled away
/// (Android FollowingLyrics).
class DesktopFollowingLyrics extends StatefulWidget {
  const DesktopFollowingLyrics({
    super.key,
    required this.state,
    required this.clock,
    required this.tools,
    this.horizontalInset = 0,
    this.followScrub = true,
    this.footFade = 0,
    this.titleCard = false,
    this.scroll,
    this.seatAt,
  });

  /// The list opens on the song's title card. Not in Focus, whose cover has the names under it.
  final bool titleCard;

  /// [LyricsView.scroll] and [LyricsView.seatAt]: Focus's ink shares them.
  final LyricsScrollController? scroll;
  final double? Function()? seatAt;

  /// Select mode, the follow flag and a line's menu.
  final DesktopLyricSession tools;

  /// [LyricsView.footFade]: the panel's pill stands over the list's foot.
  final double footFade;

  final NowPlayingContent state;
  final PlayheadClock clock;
  final double horizontalInset;

  /// [LyricsView.followScrub]: off in full-window Focus.
  final bool followScrub;

  @override
  State<DesktopFollowingLyrics> createState() => _DesktopFollowingLyricsState();
}

class _DesktopFollowingLyricsState extends State<DesktopFollowingLyrics> {
  ValueNotifier<bool> get _follow => widget.tools.follow;
  Timer? _refollow;
  double _top = 0;

  @override
  void initState() {
    super.initState();
    _follow.addListener(_onFollow);
  }

  /// A wheel or a trackpad over the lines is reading on, as a finger's drag is; not while picking lines.
  void _onSignal(PointerSignalEvent event) {
    if (event is! PointerScrollEvent || widget.tools.selecting) return;
    if (_follow.value) {
      _follow.value = false;
    } else {
      _onFollow();
    }
  }

  void _onFollow() {
    _refollow?.cancel();
    if (_follow.value) return;
    _refollow = Timer(const Duration(milliseconds: DesktopShellTokens.lyricsRefollowMs), () {
      if (mounted) _follow.value = true;
    });
  }

  @override
  void didUpdateWidget(DesktopFollowingLyrics oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.tools != widget.tools) {
      oldWidget.tools.follow.removeListener(_onFollow);
      _follow.addListener(_onFollow);
    }
    if (oldWidget.state.songKey != widget.state.songKey) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _follow.value = true;
      });
    }
  }

  @override
  void dispose() {
    _refollow?.cancel();
    _follow.removeListener(_onFollow);
    super.dispose();
  }

  /// The list's top on screen, for the lyric seat (read after layout).
  void _measure() {
    final box = context.findRenderObject() as RenderBox?;
    if (box == null || !box.hasSize || !box.attached) return;
    final top = box.localToGlobal(Offset.zero).dy;
    if ((top - _top).abs() > 0.5) setState(() => _top = top);
  }

  @override
  Widget build(BuildContext context) {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _measure();
    });
    final state = widget.state;
    final tools = widget.tools;
    final lyrics = Consumer(
      builder: (context, ref, _) => LyricsView(
        mode: LyricsListMode.full,
        showTranslation: state.showTranslation,
        lyrics: state.lyrics,
        songKey: state.songKey,
        clock: widget.clock,
        onSeek: ref.read(nowPlayingViewModelProvider.notifier).seekTo,
        title: widget.titleCard ? state.track.title : null,
        artist: widget.titleCard ? state.track.artist : null,
        autoFollow: _follow,
        upNext: state.upNext,
        durationMs: state.durationMs,
        windowTop: _top,
        horizontalInset: widget.horizontalInset,
        followScrub: widget.followScrub,
        onLineMenu: (index, position) =>
            tools.openLineMenu(context, index, ContextMenuOrigin.take() ?? position),
        onSelectLimit: tools.onSelectLimit,
        selectCaption: false,
        footFade: widget.footFade,
        scroll: widget.scroll,
        seatAt: widget.seatAt,
        emptyKeys: DesktopNoLyricsKeys(session: tools),
        emptyKeysReserve: DesktopLyricToolsMetrics.emptyKeysReserve,
      ),
    );
    return LyricToolsScope(
      controller: tools.tools,
      child: Listener(onPointerSignal: _onSignal, child: lyrics),
    );
  }
}

/// The playing song's About, expanded (Now Playing's AboutFullscreenPane), with the rows' long-press
/// sheet: Manage in Scrapbook (the album's page, on that row's editor) and Regenerate.
class _AboutPage extends ConsumerWidget {
  const _AboutPage({required this.state});

  final NowPlayingContent state;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final about = ref.watch(nowPlayingAboutProvider);
    final vm = ref.read(nowPlayingAboutProvider.notifier);
    final strings = NowPlayingStrings.of(context);
    final say = ref.read(playbackControllerProvider.notifier).showMessage;
    final track = state.track;
    void onNavigator(void Function(BuildContext navigator) open) {
      final navigator = appNavigatorKey.currentContext;
      if (navigator != null) open(navigator);
    }

    return AboutPane(
      state: about.about,
      onRetry: vm.retry,
      onOpenSettings: () => onNavigator(openSettings),
      credits: state.lyricCredits,
      facts: AboutSourceFacts.of(track),
      links: aboutLinks(track.title ?? '', track.artist, Localizations.localeOf(context).languageCode),
      onOpenLink: (link) => unawaited(ref.read(urlOpenerProvider).open(Uri.parse(link.url))),
      actions: AboutEntryActions(
        regenerating: about.regenerating,
        canManage: () => track.albumId != null,
        onManage: (entry) {
          final albumId = track.albumId;
          if (albumId == null || !(about.song?.owns(entry) ?? false)) return;
          ref.read(scrapbookFocusRequestProvider.notifier).request(track.id, edit: entry.ref);
          onNavigator((nav) => DetailRoutes.openAlbum(nav, albumId));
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
    );
  }
}

/// Full-window Focus: the ink stage ([DesktopFocusInk]) over the whole window, with the leave key and the lyric
/// tools above it. The playback bar stays over the room and fades while the pointer rests (the frame does that).
/// Closed, it stays mounted out of sight, with only the stage at rest in it.
///
/// Until the ink can be drawn (its programs or the cover are still on their way, or it can't be here at all) the room
/// before it stands in (prototype V1, owner 2026-12-03): the focus field and its dots, the cover with the artist and
/// title, and the lyrics beside it; without lyrics the cover stands alone, larger. The ink then grows over it.
///
/// The two layouts are one, on the spatial spring (0 = the cover alone, 1 = beside its lyrics). While a song's lyrics
/// are still being read the layout stays as it is: a song without any never flashed two columns on its way in.
class DesktopFocus extends ConsumerStatefulWidget {
  const DesktopFocus({
    super.key,
    required this.onExit,
    required this.lyricTools,
    this.enter = kAlwaysCompleteAnimation,
    this.bar = kAlwaysCompleteAnimation,
    this.captionEndInset = 0,
    this.topInset = 0,
    this.open = true,
    this.coverFrom,
    this.held,
  });

  final bool open;

  /// Where the playback bar has its cover (global), which grows into Focus's.
  final Rect? Function()? coverFrom;

  /// Set while the ink is still on its way out: Focus is to be kept in sight.
  final ValueNotifier<bool>? held;

  final VoidCallback onExit;
  final DesktopLyricSession lyricTools;

  /// The playback bar's fade: the lyric tools come and go with it.
  final Animation<double> bar;

  /// How far in it is. The room covers the page before the cover and the lyrics show ([roomAlpha], [contentAlpha]), and
  /// they are gone before it lets the page through again: two covers are never on screen at once.
  final Animation<double> enter;

  static double roomAlpha(double enter) => (enter / 0.4).clamp(0.0, 1.0);
  static double contentAlpha(double enter) => ((enter - 0.4) / 0.5).clamp(0.0, 1.0);

  /// The window's own buttons at the top end, and the status bar / caption strip on top.
  final double captionEndInset;
  final double topInset;

  @override
  ConsumerState<DesktopFocus> createState() => _DesktopFocusState();
}

class _DesktopFocusState extends ConsumerState<DesktopFocus> with SingleTickerProviderStateMixin {
  /// 0 = the cover alone, 1 = the lyrics beside it.
  late final SpringValue _lyrics;

  late final DesktopFocusDrive _drive = DesktopFocusDrive(widget.enter, asked: widget.open);
  late final FocusInkHost _ink = FocusInkHost(_drive);
  final GlobalKey _roomCover = GlobalKey();

  /// The stand-in room is up.
  bool _roomUp = false;

  @override
  void initState() {
    super.initState();
    _roomUp = widget.open;
    _lyrics = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
    _ink.field.addListener(_onField);
    _ink.stage.addListener(_onStage);
  }

  @override
  void didUpdateWidget(DesktopFocus oldWidget) {
    super.didUpdateWidget(oldWidget);
    assert(identical(oldWidget.enter, widget.enter));
    // With the ink at hand it grows over the page itself, and there is no room.
    if (widget.open && !oldWidget.open && _ink.stage.value <= 0 && !(_ink.ready?.call() ?? false)) _roomUp = true;
    _drive.asked = widget.open;
  }

  /// The field is 0 once the ink has the window, and when the room has gone.
  void _onField() {
    final up = _ink.field.value > 0 || (widget.open && _ink.route == FocusInkRoute.app);
    if (up != _roomUp && mounted) setState(() => _roomUp = up);
  }

  void _onStage() => widget.held?.value = _ink.stage.value > 0;

  /// The keys come and go with whatever is on screen.
  double _keysAlpha() {
    if (_ink.route == FocusInkRoute.ink) return desktopInkShown(_ink.stage.value);
    final e = widget.enter.value;
    return DesktopFocus.roomAlpha(e) * DesktopFocus.contentAlpha(e);
  }

  /// Whether the room is laid out for lyrics (null: not laid out yet).
  bool? _hasLyrics;

  void _follow(NowPlayingContent? content) {
    final has = switch (content?.lyrics) {
      null => false,
      // Most songs have them: room is kept while the first ones are read.
      LyricsLoading() => _hasLyrics ?? true,
      LyricsReady(:final sheet) => !sheet.isEmpty,
    };
    if (has == _hasLyrics) return;
    final first = _hasLyrics == null;
    _hasLyrics = has;
    first || MediaQuery.disableAnimationsOf(context) ? _lyrics.snapTo(has ? 1 : 0) : _lyrics.animateTo(has ? 1 : 0);
  }

  /// The player was emptied in Focus: its stage went without its way out, and what it held goes with it.
  void _restInk() {
    if (!mounted || ref.read(nowPlayingViewModelProvider) is NowPlayingContent) return;
    _ink
      ..rest()
      ..route = FocusInkRoute.app;
    setState(() {});
  }

  @override
  void dispose() {
    _ink.dispose();
    _drive.dispose();
    _lyrics.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(nowPlayingViewModelProvider);
    final content = state is NowPlayingContent ? state : null;
    // (the frame shows it from the first frame of its way in to the last of its way out)
    final shown = widget.open || widget.enter.value > 0.001 || _ink.stage.value > 0;
    // (closed, the room isn't laid out: the next opening takes the song as it finds it)
    shown ? _follow(content) : _hasLyrics = null;
    if (content == null && _ink.stage.value > 0) WidgetsBinding.instance.addPostFrameCallback((_) => _restInk());
    final captionEndInset = widget.captionEndInset;
    final topInset = widget.topInset;
    final onExit = widget.onExit;
    final field = ref.watch(playbackThemeProvider.select((t) => t.field));
    final colors = Theme.of(context).colorScheme;
    final strings = DesktopStrings.of(context);
    // The room comes over the page as it is; what is in it fades in on top, growing from 0.96.
    Widget staged(double Function(double enter) alpha, Widget child, {bool grow = false}) => AnimatedBuilder(
      animation: widget.enter,
      child: child,
      builder: (context, child) {
        final e = widget.enter.value;
        final content = Opacity(opacity: alpha(e), child: child);
        if (!grow) return content;
        const from = DesktopShellTokens.focusEnterScale;
        return Transform.scale(scale: from + (1 - from) * e.clamp(0.0, 1.0), child: content);
      },
    );
    final room = Material(
      color: colors.surface,
      child: Stack(
        fit: StackFit.expand,
        children: [
          NowPlayingBackground(
            field: field,
            focus: const AlwaysStoppedAnimation(1),
            isPlaying: content?.isWavePlaying ?? false,
            songProgress: () => ref.read(playheadClockProvider).progress(),
            lyricColor: colors.primary,
          ),
          staged(
            DesktopFocus.contentAlpha,
            grow: true,
            LayoutBuilder(
              builder: (context, constraints) => AnimatedBuilder(
                animation: _lyrics.animation,
                builder: (context, _) => _room(context, constraints.biggest, content, _lyrics.value.clamp(0.0, 1.0)),
              ),
            ),
          ),
        ],
      ),
    );
    final keys = PositionedDirectional(
      top: topInset + DesktopShellTokens.focusExitTop,
      // In the corner. Below the caption strip nothing is beside the row; only without a strip's height to clear does
      // it keep out of the window buttons' width.
      end: DesktopShellTokens.focusExitEnd + (topInset > 0 ? 0 : captionEndInset),
      child: AnimatedBuilder(
        animation: Listenable.merge([widget.enter, _ink.stage, _ink.field]),
        builder: (context, child) => Opacity(opacity: _keysAlpha(), child: child),
        child: Material(
          type: MaterialType.transparency,
          child: DesktopInkKeys(
            host: _ink,
            child: Builder(
              builder: (context) => Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  if (content != null) DesktopFocusLyricTools(session: widget.lyricTools, bar: widget.bar),
                  const SizedBox(width: DesktopLyricToolsMetrics.focusExitGap),
                  // (over the ink it stands on the tools' own ground: the cover may be under it)
                  IconButton(
                    tooltip: strings.exitFocus,
                    onPressed: onExit,
                    style: IconButton.styleFrom(
                      backgroundColor: Theme.of(context).colorScheme.surfaceContainerHighest.withValues(
                        alpha: DesktopLyricToolsMetrics.focusFillAlpha * (_ink.look.value?.shown ?? 0),
                      ),
                    ),
                    icon: Icon(YoinSymbols.fullscreenExit, color: Theme.of(context).colorScheme.onSurface),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
    return Stack(
      fit: StackFit.expand,
      children: [
        if (shown && (_roomUp || content == null))
          KeyedSubtree(key: const ValueKey('focus-room'), child: staged(DesktopFocus.roomAlpha, room)),
        if (content != null)
          DesktopFocusInk(
            key: const ValueKey('focus-ink'),
            host: _ink,
            open: widget.open,
            content: content,
            tools: widget.lyricTools,
            bar: widget.bar,
            top: topInset + DesktopShellTokens.focusExitTop + DesktopLyricToolsMetrics.focusKey + 2 * DesktopLyricToolsMetrics.pillPadding,
            coverFrom: () => widget.coverFrom?.call(),
            roomCover: () => desktopRectOf(_roomCover.currentContext),
            onExit: onExit,
          ),
        if (shown) keys,
      ],
    );
  }

  /// The cover with its names, and the lyrics beside it, [p] of the way from alone to beside.
  Widget _room(BuildContext context, Size size, NowPlayingContent? content, double p) {
    const bottomRoom = DesktopShellTokens.barHeight + DesktopShellTokens.gap * 3;
    const start = DesktopShellTokens.focusStart;
    final width = size.width - start - DesktopShellTokens.focusEnd;
    double coverAt(double share, double titles) => math.max(
      DesktopShellTokens.focusCoverMin,
      math.min(size.width * share, size.height - bottomRoom - titles),
    );
    final alone = coverAt(DesktopShellTokens.focusCoverShareAlone, DesktopShellTokens.focusTitleReserveAlone);
    final beside = coverAt(DesktopShellTokens.focusCoverShareWithLyrics, DesktopShellTokens.focusTitleReserveWithLyrics);
    final cover = lerpDouble(alone, beside, p)!;
    final lyricsAlpha = ((p - 0.4) / 0.6).clamp(0.0, 1.0);
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    // Centred under the cover alone, at its start beside the lyrics.
    Widget line(String text, TextStyle style, {int maxLines = 1}) => SizedBox(
      width: cover,
      child: Align(
        alignment: AlignmentDirectional.lerp(AlignmentDirectional.center, AlignmentDirectional.centerStart, p)!,
        heightFactor: 1,
        child: Text(
          text,
          maxLines: maxLines,
          overflow: TextOverflow.ellipsis,
          textAlign: p > 0.5 ? TextAlign.start : TextAlign.center,
          style: style,
        ),
      ),
    );
    return Padding(
      padding: EdgeInsetsDirectional.only(top: widget.topInset + DesktopShellTokens.focusTop, bottom: bottomRoom),
      child: Stack(
        fit: StackFit.expand,
        children: [
          PositionedDirectional(
            start: start + math.max(0.0, (width - alone) / 2) * (1 - p),
            top: 0,
            bottom: 0,
            width: cover,
            child: Center(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  CoverArt(
                    key: _roomCover,
                    cover: content?.track.coverArt,
                    size: cover,
                    radius: DesktopShellTokens.focusCoverRadius,
                    requestSize: DesktopShellTokens.focusCoverRequest,
                  ),
                  const SizedBox(height: DesktopShellTokens.focusTitleGap),
                  if (content != null) ...[
                    line(
                      content.track.artist ?? '',
                      theme.textTheme.bodyMedium!.copyWith(color: colors.onSurfaceVariant),
                    ),
                    line(
                      content.track.title ?? '',
                      theme.textTheme.headlineMedium!.copyWith(color: colors.onSurface),
                      maxLines: 2,
                    ),
                  ],
                ],
              ),
            ),
          ),
          if (content != null && lyricsAlpha > 0)
            PositionedDirectional(
              start: start + beside + DesktopShellTokens.focusColumnGap,
              end: DesktopShellTokens.focusEnd,
              top: 0,
              bottom: 0,
              child: IgnorePointer(
                ignoring: lyricsAlpha < 0.5,
                child: Opacity(
                  opacity: lyricsAlpha,
                  child: DesktopFollowingLyrics(
                    state: content,
                    clock: ref.watch(playheadClockProvider),
                    tools: widget.lyricTools,
                    followScrub: false,
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}
