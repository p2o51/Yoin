import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../nowplaying/focus_ink/focus_desktop_plan.dart';
import '../nowplaying/focus_ink/focus_ink_drive.dart';
import '../nowplaying/focus_ink/focus_ink_host.dart';
import '../nowplaying/focus_ink/focus_ink_plans.dart';
import '../nowplaying/focus_ink/focus_ink_stage.dart';
import '../nowplaying/focus_ink/focus_ink_taps.dart';
import '../nowplaying/focus_ink/focus_ink_tint.dart';
import '../nowplaying/focus_ink/ink_color.dart';
import '../nowplaying/focus_ink/ink_idle.dart';
import '../nowplaying/focus_ink/ink_math.dart' show sstep;
import '../nowplaying/focus_ink/ink_params.dart';
import '../nowplaying/focus_ink/interact.dart' show FocusLikeGate;
import '../nowplaying/focus_ink/key_inks.dart';
import '../nowplaying/lyrics_logic.dart' show LyricRow, LyricSheet;
import '../nowplaying/lyrics_view.dart';
import '../nowplaying/marquee.dart';
import '../nowplaying/now_playing_view_model.dart';
import '../nowplaying/transport_pulse.dart' show lyricFlowForward;
import '../nowplaying/transport_signal.dart';
import '../nowplaying/playhead_clock.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/spring_cross_fade.dart';
import 'desktop_lyric_tools.dart';
import 'desktop_now_playing.dart' show DesktopFollowingLyrics;

/// The desktop shell's Focus as the ink stage takes it: [focus] is the frame's own spring.
class DesktopFocusDrive extends ChangeNotifier implements FocusInkDrive {
  DesktopFocusDrive(this.focus, {required bool asked}) : _asked = asked;

  @override
  final Animation<double> focus;

  bool _asked;
  @override
  bool get asked => _asked;
  set asked(bool value) {
    if (value == _asked) return;
    _asked = value;
    notifyListeners();
  }

  @override
  bool get offered => true;
  @override
  List<Listenable> get dismissing => const [];
  @override
  double dismissedAfter(double before) => 0;
}

/// Where [context]'s box is in the window (null: not laid out).
Rect? desktopRectOf(BuildContext? context) {
  final box = context?.findRenderObject();
  if (box is! RenderBox || !box.attached || !box.hasSize) return null;
  return MatrixUtils.transformRect(box.getTransformTo(null), Offset.zero & box.size);
}

/// How much of the keys and the type over the ink shows at the stage's progress [e].
double desktopInkShown(double e) => sstep(0.5, 1, e);

/// Full-window Focus on the ink (Android FocusInkStage in its two columns, or one in a near-square window): the cover
/// grows out of the playback bar's, its ink takes the window, and the timed lyrics are set in it. Closed, only the stage
/// is here, at rest, with the next opening's cover in hand.
///
/// The ink sets the plain lines. Whatever it can't show is the app's own list's, over the same ink and in its colours:
/// a translation, reading on with the wheel, picking lines, lyrics without times, or no glyphs. They cross-fade, the
/// line being sung in the same place.
class DesktopFocusInk extends ConsumerStatefulWidget {
  const DesktopFocusInk({
    super.key,
    required this.host,
    required this.open,
    required this.content,
    required this.tools,
    required this.bar,
    required this.top,
    required this.coverFrom,
    required this.roomCover,
    required this.onExit,
  });

  final FocusInkHost host;
  final bool open;
  final NowPlayingContent content;
  final DesktopLyricSession tools;

  /// How much of the playback bar shows.
  final Animation<double> bar;

  /// The foot of the keys at the window's top.
  final double top;

  /// Where the bar has the cover, and where the stand-in room has it (global; null: nowhere).
  final Rect? Function() coverFrom;
  final Rect? Function() roomCover;
  final VoidCallback onExit;

  @override
  ConsumerState<DesktopFocusInk> createState() => _DesktopFocusInkState();
}

class _DesktopFocusInkState extends ConsumerState<DesktopFocusInk> with TickerProviderStateMixin {
  final NowPlayingTransportSignal _signal = NowPlayingTransportSignal();
  final FocusLyricsLaid _laid = FocusLyricsLaid();
  final FocusLikeGate _likeGate = FocusLikeGate();
  final Stopwatch _watch = Stopwatch()..start();
  late final SpringValue _presence = SpringValue(
    vsync: this,
    initial: 1,
    spring: YoinSprings.of(MotionTokens.stageSettle),
  );

  /// How much of the app's list shows in the ink lines' place.
  late final SpringValue _list = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultEffects);
  /// The bar is away.
  late final Animation<double> _atEase = ReverseAnimation(widget.bar);
  bool _listWanted = false;
  Timer? _back;
  LyricsScrollController _scroll = LyricsScrollController();

  /// The ink is on screen; [_standing]: all the way in. (What stands on it is mounted no sooner than it is needed: the
  /// stand-in room has its own, and the way in is to stay light.)
  bool _up = false;
  bool _standing = false;
  int _direction = 1;
  MouseCursor _cursor = MouseCursor.defer;

  /// The bar's cover, in a window of [_fromSize].
  Rect? _from;
  Size _fromSize = Size.zero;

  /// The stand-in room's, once that stands.
  Rect? _room;

  FocusInkHost get _host => widget.host;
  bool get _reduced => MediaQuery.disableAnimationsOf(context);
  bool get _listOn => _list.value > 0.5;

  @override
  void initState() {
    super.initState();
    _host
      ..controlsShown = (() => widget.bar.value.clamp(0.0, 1.0))
      ..onLine = _onLine
      ..planFor = null
      ..statusBar = false
      ..lyricsReturn = false
      ..formatShown.value = false;
    _host.stage.addListener(_onStage);
    _host.drive.focus.addListener(_onFocus);
    _host.linesFailed.addListener(_syncList);
    _laid.addListener(_onLaid);
    _list.animation.addListener(_onList);
    widget.tools.addListener(_syncList);
    widget.tools.follow.addListener(_syncList);
    WidgetsBinding.instance.addPostFrameCallback((_) => _sync());
  }

  @override
  void didUpdateWidget(DesktopFocusInk old) {
    super.didUpdateWidget(old);
    assert(identical(old.host, widget.host));
    if (old.tools != widget.tools) {
      old.tools.removeListener(_syncList);
      old.tools.follow.removeListener(_syncList);
      widget.tools.addListener(_syncList);
      widget.tools.follow.addListener(_syncList);
    }
    if (old.open != widget.open) {
      _measure();
    }
    if (old.content.songKey != widget.content.songKey) {
      _direction = lyricFlowForward(old.content.currentIndex, widget.content.currentIndex) ? 1 : -1;
      _host.hoverLine = null;
      final before = _scroll;
      _scroll = LyricsScrollController();
      WidgetsBinding.instance.addPostFrameCallback((_) => before.dispose());
      _back?.cancel();
    }
    WidgetsBinding.instance.addPostFrameCallback((_) => _sync());
  }

  @override
  void dispose() {
    _back?.cancel();
    _host.stage.removeListener(_onStage);
    _host.drive.focus.removeListener(_onFocus);
    _host.linesFailed.removeListener(_syncList);
    widget.tools.removeListener(_syncList);
    widget.tools.follow.removeListener(_syncList);
    _host
      ..planFor = null
      ..onLine = null
      ..controlsShown = (() => 1);
    _laid.dispose();
    _presence.dispose();
    _list.dispose();
    _scroll.dispose();
    _signal.dispose();
    super.dispose();
  }

  void _onStage() {
    final up = _host.stage.value > 0;
    final standing = up && (_standing || _host.stage.value >= 0.999);
    if (up != _up || standing != _standing) {
      setState(() {
        _up = up;
        _standing = standing;
      });
    }
  }

  /// The app's own way in has arrived: the ink, late, takes over from where the room has the cover.
  void _onFocus() {
    if (!widget.open || _host.route != FocusInkRoute.app || _host.drive.focus.value < 0.999) return;
    _measure();
  }

  void _onList() {
    _host.listShown.value = _list.value.clamp(0.0, 1.0);
    _host.wake();
  }

  void _onLine() {
    _signal.lyricLineChanged();
    // (it has moved on from under the mouse)
    if (_host.hoverLine != null) _point(MouseCursor.defer);
    _host.hoverLine = null;
  }

  // ---- lyrics, and who shows them ----

  LyricSheet? get _sheet => switch (widget.content.lyrics) {
    LyricsReady(:final sheet) when !sheet.isEmpty => sheet,
    _ => null,
  };

  void _sync() {
    if (!mounted) return;
    _laid.update(
      songId: widget.content.songKey,
      hasLines: _sheet != null,
      loading: widget.content.lyrics is LyricsLoading,
    );
    _syncList();
  }

  void _onLaid() {
    if (!mounted) return;
    _reduced || _host.stage.value <= 0 ? _presence.snapTo(_laid.target) : _presence.animateTo(_laid.target);
  }

  void _syncList() {
    if (!mounted) return;
    final sheet = _sheet;
    final wanted =
        sheet != null &&
        (!sheet.isSynced ||
            widget.content.showTranslation ||
            widget.tools.selecting ||
            !widget.tools.follow.value ||
            _host.linesFailed.value);
    if (wanted) {
      _back?.cancel();
      _back = null;
      _setList(true);
    } else if (_listWanted && !(_back?.isActive ?? false)) {
      // Back to the ink once the list has glided to the line being sung (and shut its translations).
      if (sheet == null || _reduced || _host.stage.value <= 0) {
        _setList(false);
      } else {
        _back = Timer(_listBack, () => mounted ? _setList(false) : null);
      }
    }
  }

  void _setList(bool on) {
    if (on == _listWanted) return;
    setState(() => _listWanted = on);
    if (on) {
      _host.hoverLine = null;
      _point(MouseCursor.defer);
    }
    final to = on ? 1.0 : 0.0;
    _reduced || _host.stage.value <= 0 ? _list.snapTo(to) : _list.animateTo(to);
  }

  /// The wheel, or a finger, over the ink's lines: reading on is the list's, which goes along from here.
  void _readOn(double delta) {
    widget.tools.follow.value = false;
    if (_scroll.hasClients && delta != 0) _scroll.position.pointerScroll(delta);
  }

  bool _onLines(Offset at) => !_listOn && _host.settled && (_host.onColumn?.call(at) ?? false);

  /// The sheet's row the ink's line [index] is (the ink leaves out the empty ones).
  int? _rowOf(int index) {
    var at = -1;
    for (final (i, row) in (_sheet?.rows ?? const <LyricRow>[]).indexed) {
      if (row.startMs != null && row.text.trim().isNotEmpty && ++at == index) return i;
    }
    return null;
  }

  void _seek(int ms) {
    _signal.recordSeek();
    ref.read(nowPlayingViewModelProvider.notifier).seekTo(ms);
  }

  void _like() {
    final content = widget.content;
    if (_likeGate.shouldLike(content.songKey, starred: content.isStarred, nowMs: _watch.elapsedMilliseconds)) {
      unawaited(Future.sync(ref.read(nowPlayingViewModelProvider.notifier).toggleFavorite));
    }
  }

  // ---- the mouse ----

  void _onHover(Offset at) {
    final line = _listOn ? null : _host.lineAt?.call(at)?.line;
    if (line != _host.hoverLine) {
      _host.hoverLine = line;
      _host.wake();
    }
    final onCover = !_listOn && _host.settled && (_host.onCover?.call(at) ?? false);
    _point(line != null || onCover ? SystemMouseCursors.click : MouseCursor.defer);
  }

  void _point(MouseCursor cursor) {
    if (cursor != _cursor && mounted) setState(() => _cursor = cursor);
  }

  // ---- places ----

  /// Where the bar and the stand-in room have the cover, as laid out by this frame's end (the bar's stands still but for
  /// the window's size). The stage's next step takes it.
  void _measure() => WidgetsBinding.instance.addPostFrameCallback((_) {
    if (!mounted) return;
    final box = context.findRenderObject();
    if (box is! RenderBox || !box.attached || !box.hasSize) return;
    Rect? here(Rect? r) => r == null ? null : box.globalToLocal(r.topLeft) & r.size;
    _from = here(widget.coverFrom());
    _room = here(widget.roomCover());
    _fromSize = box.size;
    _host.plan = _host.planFor?.call(box.size) ?? _host.plan;
  });

  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, constraints) {
      final size = constraints.biggest;
      final text = Theme.of(context).textTheme;
      final scaler = MediaQuery.textScalerOf(context);
      final foot = MediaQuery.viewPaddingOf(context).bottom + DesktopShellTokens.gap;
      final track = widget.content.track;
      FocusInkPlan? planFor(Size size) {
        if (size.isEmpty) return null;
        final (:artist, :title) = _styles(text, size);
        double line(TextStyle s) => scaler.scale(s.fontSize!) * (s.height ?? 1.3);
        final from = _from;
        return focusDesktopPlan(
          size: size,
          top: widget.top,
          barTop: size.height - foot - DesktopShellTokens.barHeight,
          titleHeight: line(artist) + NowPlayingTokens.heroLineGap + line(title),
          titleInk: measureFocusTitleInk(
            context,
            title: track.title ?? '',
            titleStyle: title,
            artist: track.artist ?? '',
            artistStyle: artist,
          ),
          // (the bar's cover stands at the window's end and foot)
          from: from?.shift(Offset(size.width - _fromSize.width, size.height - _fromSize.height)),
          appCover: _room,
        );
      }

      final plan = planFor(size);
      _host
        ..planFor = planFor
        ..plan = plan;
      if (size != _fromSize) {
        _measure();
      }
      return NowPlayingSignalScope(
        signal: _signal,
        child: Stack(
          fit: StackFit.expand,
          children: [
            FocusInkStage(
              host: _host,
              signal: _signal,
              state: widget.content,
              clock: ref.watch(playheadClockProvider),
              direction: _direction,
              atEase: _atEase,
              linePresence: _presence.animation,
            ),
            if (_up && plan != null) ...[
              _title(plan, _styles(text, size)),
              _mouse(),
              if (_sheet != null && (_standing || _listWanted)) _lyricList(plan, size.height),
            ],
          ],
        ),
      );
    },
  );

  static ({TextStyle artist, TextStyle title}) _styles(TextTheme text, Size size) {
    final artist = text.titleMedium!;
    return (
      artist: artist.copyWith(fontSize: artist.fontSize! * 0.9, height: (artist.height ?? 1.5) / 0.9),
      title: size.height < FocusDesktopMetrics.largeTitleFrom ? text.headlineMedium! : text.displaySmall!,
    );
  }

  /// The artist and the title in the palette's inks; without lyrics they stand in the cover's own column.
  Widget _title(FocusInkPlan plan, ({TextStyle artist, TextStyle title}) styles) {
    final track = widget.content.track;
    final title = track.title ?? '';
    return AnimatedBuilder(
      animation: Listenable.merge([_presence.animation, _host.stage]),
      child: IgnorePointer(
        child: RepaintBoundary(
          child: FocusInkTint(
            host: _host,
            child: Builder(
              builder: (context) {
                final colors = Theme.of(context).colorScheme;
                return SpringCrossFade(
                  childKey: widget.content.songKey,
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.end,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Text(
                        track.artist ?? '',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: styles.artist.copyWith(color: colors.onSurfaceVariant),
                      ),
                      const SizedBox(height: NowPlayingTokens.heroLineGap),
                      Marquee(
                        key: ValueKey(title),
                        text: title,
                        style: styles.title.copyWith(color: colors.onSurface),
                      ),
                    ],
                  ),
                );
              },
            ),
          ),
        ),
      ),
      builder: (context, child) {
        final solo = plan.solo;
        final alone = solo == null ? 0.0 : 1 - _presence.value.clamp(0.0, 1.0);
        final at = plan.title;
        return Positioned(
          left: at.left + ((solo?.columnX ?? 0) - at.left) * alone,
          top: at.top,
          width: at.width + ((solo?.columnWidth ?? 0) - at.width) * alone,
          height: at.height,
          child: Opacity(
            opacity: desktopInkShown(_host.stage.value),
            alwaysIncludeSemantics: true,
            child: child,
          ),
        );
      },
    );
  }

  /// Clicks on a line, the pool and the cover, and the wheel over the lines.
  Widget _mouse() {
    final content = widget.content;
    return MouseRegion(
      cursor: _cursor,
      opaque: false,
      onHover: (e) => _onHover(e.localPosition),
      onExit: (_) => _onHover(const Offset(-1, -1)),
      child: Listener(
        onPointerSignal: (e) {
          if (e is PointerScrollEvent && _onLines(e.localPosition)) _readOn(e.scrollDelta.dy);
        },
        child: GestureDetector(
          excludeFromSemantics: true,
          supportedDevices: const {PointerDeviceKind.touch, PointerDeviceKind.stylus, PointerDeviceKind.trackpad},
          onVerticalDragUpdate: (d) {
            if (_listOn || _onLines(d.localPosition)) _readOn(-d.delta.dy);
          },
          onSecondaryTapUp: (d) {
            final line = _host.lineAt?.call(d.localPosition)?.line;
            final row = line == null ? null : _rowOf(line);
            if (row != null) widget.tools.openLineMenu(context, row, d.globalPosition);
          },
          child: FocusInkTaps(
            host: _host,
            hidden: () => widget.bar.value < 0.01,
            onCoverTap: widget.onExit,
            // (the desktop's song menu is the bar's and the pages')
            onCoverMenu: (_) {},
            onLike: content.canFavorite ? _like : null,
            onSeek: _seek,
          ),
        ),
      ),
    );
  }

  /// The app's own list in the ink's column, unseen while the ink has the lines (screen readers find it there).
  Widget _lyricList(FocusInkPlan plan, double height) {
    const pad = NowPlayingTokens.columnPadding;
    final bottom = plan.lyricsBottom - (plan.twoColumn ? 0 : FocusDesktopMetrics.lyricsBarGap);
    // (over the one column's cover the paper comes up as far as the list needs to be read in)
    final top = plan.twoColumn
        ? plan.lyricsTop
        : math.max(widget.top, math.min(plan.lyricsTop, bottom - height * _oneColumnList));
    _host.listAt = Rect.fromLTRB(plan.lyricLeft, top, plan.lyricLeft + plan.lyricWidth, bottom);
    return Positioned(
      left: plan.lyricLeft - pad,
      top: top,
      width: plan.lyricWidth + 2 * pad,
      height: math.max(0, bottom - top),
      child: AnimatedBuilder(
        animation: Listenable.merge([_list.animation, _host.stage]),
        child: RepaintBoundary(
          child: _ListInks(
            host: _host,
            child: DesktopFollowingLyrics(
              state: widget.content,
              clock: ref.watch(playheadClockProvider),
              tools: widget.tools,
              followScrub: false,
              scroll: _scroll,
              seatAt: () {
                final y = _host.settledLineY?.call();
                return y == null ? null : y - top;
              },
            ),
          ),
        ),
        builder: (context, child) => IgnorePointer(
          ignoring: !_listOn,
          child: Opacity(
            opacity: _list.value.clamp(0.0, 1.0) * desktopInkShown(_host.stage.value),
            alwaysIncludeSemantics: true,
            child: child,
          ),
        ),
      ),
    );
  }
}

/// How long the list stays once it follows the song again: its glide to the line being sung.
const Duration _listBack = Duration(milliseconds: 450);

/// The list's height in the one column, as a share of the window's.
const double _oneColumnList = 0.45;

Color _colour(Rgb c) => Color.from(alpha: 1, red: c[0].clamp(0, 1), green: c[1].clamp(0, 1), blue: c[2].clamp(0, 1));

/// [child] in the ink's inks: the title's for the lines and the one being sung, a picked block in the keys' strong
/// ink; set as large as the ink's own lines.
class _ListInks extends StatelessWidget {
  const _ListInks({required this.host, required this.child});
  final FocusInkHost host;
  final Widget child;

  @override
  Widget build(BuildContext context) => ValueListenableBuilder(
    valueListenable: host.look,
    child: child,
    builder: (context, look, child) {
      final theme = Theme.of(context);
      final line = theme.textTheme.headlineSmall!;
      final scheme = theme.colorScheme;
      return Theme(
        data: theme.copyWith(
          textTheme: theme.textTheme.copyWith(
            headlineSmall: line.copyWith(fontSize: FocusInkParams.fsActive, height: FocusInkParams.lineHeight),
          ),
          colorScheme: look == null
              ? scheme
              : scheme.copyWith(
                  onSurface: _colour(look.title),
                  onSurfaceVariant: _colour(look.title),
                  primary: _colour(look.title),
                  primaryContainer: _colour(look.keys.strong.fill),
                  onPrimaryContainer: _colour(look.keys.strong.glyph),
                ),
        ),
        child: child!,
      );
    },
  );
}

/// The leave key and the lyric tools over the ink: their pill and their glyphs in the keys' inks, by as much as the ink
/// is there.
class DesktopInkKeys extends StatelessWidget {
  const DesktopInkKeys({super.key, required this.host, required this.child});
  final FocusInkHost host;
  final Widget child;

  @override
  Widget build(BuildContext context) => ValueListenableBuilder(
    valueListenable: host.look,
    child: child,
    builder: (context, look, child) {
      final theme = Theme.of(context);
      final t = look?.shown ?? 0;
      if (look == null || t <= 0.001) return Theme(data: theme, child: child!);
      final c = theme.colorScheme;
      Color to(Color from, Rgb ink) => Color.lerp(from, _colour(ink), t)!;
      final k = look.keys;
      return Theme(
        data: theme.copyWith(
          colorScheme: c.copyWith(
            surfaceContainerHighest: to(c.surfaceContainerHighest, k.quiet.fill),
            // (the vocal level's empty part, inside the pill)
            surfaceContainerLow: to(c.surfaceContainerLow, focusKeyTrack(k)),
            onSurface: to(c.onSurface, k.quiet.glyph),
            onSurfaceVariant: to(c.onSurfaceVariant, k.quiet.glyph),
            primary: to(c.primary, k.strong.fill),
            onPrimary: to(c.onPrimary, k.strong.glyph),
            secondaryContainer: to(c.secondaryContainer, k.strong.fill),
            onSecondaryContainer: to(c.onSecondaryContainer, k.strong.glyph),
          ),
        ),
        child: child!,
      );
    },
  );
}
