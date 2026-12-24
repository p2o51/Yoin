import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../theme/motion.dart';
import '../../theme/playback_theme.dart';
import '../about_logic.dart';
import '../about_view_model.dart';
import '../edge_dot_band.dart';
import '../now_playing_spine.dart';
import '../now_playing_view_model.dart';
import '../transport_signal.dart';
import 'entry.dart';
import 'focus_ink_host.dart';
import 'focus_ink_tint.dart';
import 'ink_math.dart';

/// What stands on the ink besides the player's own type: the edge dots, the cover's spine, and the song's facts.
class FocusInkOverlay extends ConsumerWidget {
  const FocusInkOverlay({
    super.key,
    required this.host,
    required this.state,
    required this.spine,
    required this.about,
    required this.atEase,
    required this.linePresence,
    required this.upright,
  });

  final FocusInkHost host;
  final NowPlayingContent? state;

  /// Their places: the spine's strip (x y w h), the facts' block (left, top, width, bottom); null: none.
  final ValueListenable<List<double>?> spine;
  final ValueListenable<List<double>?> about;
  final Animation<double> atEase;
  final Animation<double> linePresence;

  /// The single column in a window taller than it is wide: it keeps its shape without lyrics.
  final bool upright;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final playing = state;
    if (playing == null) return const SizedBox.expand();
    final track = playing.track;
    // The credits and the plain facts; the format has its own tags.
    final labels = SpineLabels.of(context);
    final items = [
      for (final item in spineItems(
        entries: switch (ref.watch(nowPlayingAboutProvider.select((a) => a.about))) {
          AboutReady(:final entries) => entries,
          _ => const [],
        },
        credits: playing.lyricCredits,
        facts: SpineSourceFacts.of(track),
        albumName: track.album ?? '',
        artist: track.artist ?? '',
        title: track.title ?? '',
        labels: labels,
      ))
        if (item.label != labels.quality) item,
    ];
    return ListenableBuilder(
      listenable: Listenable.merge([host.poolActive, spine, about]),
      builder: (context, _) {
        if (!host.poolActive.value) return const SizedBox.expand();
        final strip = spine.value;
        final block = about.value;
        return Stack(
          fit: StackFit.expand,
          children: [
            Positioned.fill(
              child: _EdgeDots(host: host, state: playing),
            ),
            if (strip != null && items.isNotEmpty)
              Positioned(
                left: strip[0],
                top: strip[1],
                width: strip[2],
                height: strip[3],
                child: _Shown(
                  of: [host.stage, linePresence, host.listShown],
                  alpha: () => _last(host) * (1 - host.listShown.value) * (upright ? 1 : linePresence.value.clamp(0.0, 1.0)),
                  child: FocusInkTint(
                    host: host,
                    child: _Spine(host: host, items: items, songKey: playing.songKey, thickness: strip[2], length: strip[3]),
                  ),
                ),
              ),
            if (block != null)
              Positioned(
                left: block[0],
                top: block[1],
                width: math.min(block[2], _aboutMaxWidth),
                height: math.max(0, block[3] - block[1]),
                child: FocusInkTint(
                  host: host,
                  child: _About(
                    host: host,
                    songKey: playing.songKey,
                    items: items,
                    height: math.max(0, block[3] - block[1]),
                    atEase: atEase,
                    linePresence: linePresence,
                  ),
                ),
              ),
          ],
        );
      },
    );
  }
}

const double _aboutMaxWidth = 360;

/// They come in over the entry's last stretch, and leave first.
double _last(FocusInkHost host) => sstep(0.6, 1, host.stage.value);

/// [child] at [alpha], read as [of] changes.
class _Shown extends StatelessWidget {
  const _Shown({required this.of, required this.alpha, required this.child});
  final List<Listenable> of;
  final double Function() alpha;
  final Widget child;

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: Listenable.merge(of),
    builder: (context, child) => Opacity(opacity: alpha().clamp(0.0, 1.0), child: child),
    child: child,
  );
}

double _measure(BuildContext context, InlineSpan text, TextStyle style) {
  final painter = TextPainter(
    text: TextSpan(style: style, children: [text]),
    textDirection: Directionality.of(context),
    textScaler: MediaQuery.textScalerOf(context),
    maxLines: 1,
  )..layout();
  final width = painter.width;
  painter.dispose();
  return width;
}

class _Spine extends StatefulWidget {
  const _Spine({
    required this.host,
    required this.items,
    required this.songKey,
    required this.thickness,
    required this.length,
  });
  final FocusInkHost host;
  final List<SpineItem> items;
  final String songKey;
  final double thickness;
  final double length;

  @override
  State<_Spine> createState() => _SpineState();
}

class _SpineState extends State<_Spine> with SingleTickerProviderStateMixin {
  int _showing = 0;

  /// The ground comes up under the fact it shows, and follows as they turn.
  late final SpringValue _ink = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultEffects);

  @override
  void initState() {
    super.initState();
    _ink.animation.addListener(_tell);
  }

  void _tell() => widget.host.spineInk.value = _ink.value;

  @override
  void didUpdateWidget(_Spine oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.songKey != widget.songKey) _showing = 0;
  }

  @override
  void dispose() {
    _ink.dispose();
    widget.host.spineInk.value = 0;
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final item = widget.items[_showing % widget.items.length];
    final text = item.label.isEmpty ? item.value : '${item.label}  ${item.value}';
    final set = _measure(context, TextSpan(text: text), Theme.of(context).textTheme.labelLarge!);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _ink.value == 0 ? _ink.snapTo(set) : _ink.animateTo(set);
    });
    return ExcludeSemantics(
      child: ValueListenableBuilder(
        valueListenable: widget.host.look,
        builder: (context, look, _) => NowPlayingSpine(
          items: widget.items,
          songKey: widget.songKey,
          length: widget.length,
          thickness: widget.thickness,
          // Over the pool the label takes the ink whole: a dark cover's foot leaves small type no room to stand back.
          quiet: 0.6 + 0.4 * (look?.shown ?? 0).clamp(0.0, 1.0),
          onCurrent: (i) => setState(() => _showing = i),
        ),
      ),
    );
  }
}

/// The facts the spine reads, set over the title where the controls stood: a page at a time, one after the other.
class _About extends StatefulWidget {
  const _About({
    required this.host,
    required this.songKey,
    required this.items,
    required this.height,
    required this.atEase,
    required this.linePresence,
  });
  final FocusInkHost host;
  final String songKey;
  final List<SpineItem> items;
  final double height;
  final Animation<double> atEase;
  final Animation<double> linePresence;

  @override
  State<_About> createState() => _AboutState();
}

class _AboutState extends State<_About> with SingleTickerProviderStateMixin {
  static const _pageTime = Duration(seconds: 9);

  int _page = 0;
  int _shownPage = 0;
  Timer? _turn;
  late final AnimationController _fade;

  @override
  void initState() {
    super.initState();
    _fade = AnimationController(vsync: this, value: 1, duration: const Duration(milliseconds: 450));
    _turn = Timer.periodic(_pageTime, (_) => _next());
    for (final l in _alphaOf) {
      l.addListener(_tell);
    }
  }

  @override
  void didUpdateWidget(_About oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.songKey != widget.songKey) _page = _shownPage = 0;
  }

  @override
  void dispose() {
    _turn?.cancel();
    for (final l in _alphaOf) {
      l.removeListener(_tell);
    }
    _fade.dispose();
    widget.host
      ..aboutInk.value = null
      ..aboutShown.value = 0;
    super.dispose();
  }

  List<Listenable> get _alphaOf => [widget.host.stage, widget.atEase, widget.linePresence];

  Future<void> _next() async {
    if (!mounted || _alpha() <= 0) return;
    _page++;
    if (MediaQuery.disableAnimationsOf(context)) {
      setState(() => _shownPage = _page);
      return;
    }
    // Out, then in: in the same place both at once are a blot, not words.
    await _fade.reverse().orCancel.catchError((Object _) {});
    if (!mounted) return;
    setState(() => _shownPage = _page);
    unawaited(_fade.forward());
  }

  double _alpha() {
    final plan = widget.host.plan;
    final two = plan?.twoColumn ?? false;
    final laid = widget.linePresence.value.clamp(0.0, 1.0);
    final ease = widget.atEase.value.clamp(0.0, 1.0);
    if (!two) return _last(widget.host) * ease * (1 - laid);
    // Beside the lyrics they stand where the controls do, and take turns with them; without lyrics there is room
    // for both.
    final beside = ease * laid;
    final solo = 1 - laid;
    return _last(widget.host) * (beside + (1 - beside) * solo * solo) * (plan?.solo?.shown(solo) ?? 1);
  }

  void _tell() => widget.host.aboutShown.value = _rows.isEmpty ? 0 : _alpha();

  List<SpineItem> get _rows {
    final portrait = !(widget.host.plan?.twoColumn ?? false);
    // (without a label it is the album, the artist and the title, which stand just below)
    final items = [
      for (final i in widget.items)
        if (i.label.isNotEmpty) i,
    ];
    if (!portrait) items.sort((a, b) => (a.label.length + a.value.length).compareTo(b.label.length + b.value.length));
    return items;
  }

  @override
  Widget build(BuildContext context) {
    final items = _rows;
    if (items.isEmpty) return const SizedBox.shrink();
    final theme = Theme.of(context);
    final style = theme.textTheme.labelLarge!;
    final line = MediaQuery.textScalerOf(context).scale(style.fontSize!) * (style.height ?? 1.4);
    const gap = 6.0;
    final portrait = !(widget.host.plan?.twoColumn ?? false);
    final rows = portrait ? 1 : (widget.height / (line + gap)).floor().clamp(1, 2);
    final pages = (items.length + rows - 1) ~/ rows;
    final page = _shownPage % pages;
    final set = items.skip(page * rows).take(rows).toList();
    InlineSpan span(SpineItem item) => TextSpan(
      children: [
        TextSpan(
          text: '${item.label}  ',
          style: TextStyle(color: theme.colorScheme.onSurfaceVariant),
        ),
        TextSpan(text: item.value),
      ],
    );
    final ink = Size(
      math.min(_aboutMaxWidth, set.map((i) => _measure(context, span(i), style)).reduce(math.max)),
      set.length * (line + gap),
    );
    if (widget.host.aboutInk.value != ink) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        widget.host.aboutInk.value = ink;
        _tell();
      });
    }
    return _Shown(
      of: [..._alphaOf, _fade],
      alpha: () => _alpha() * Curves.easeInOut.transform(_fade.value),
      child: OverflowBox(
        alignment: AlignmentDirectional.bottomStart,
        minHeight: 0,
        maxHeight: double.infinity,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            for (final item in set)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: gap / 2),
                child: Text.rich(
                  span(item),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: style.copyWith(color: theme.colorScheme.onSurface),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

/// The dots along the screen's edge, on the ink (Android FocusBandOverlay): a burst as Focus opens or the song
/// changes, a soft swell with each line, gone after a few seconds. Nothing ticks once they are.
class _EdgeDots extends ConsumerStatefulWidget {
  const _EdgeDots({required this.host, required this.state});
  final FocusInkHost host;
  final NowPlayingContent state;

  @override
  ConsumerState<_EdgeDots> createState() => _EdgeDotsState();
}

class _EdgeDotsState extends ConsumerState<_EdgeDots> with TickerProviderStateMixin {
  final EdgeBandState _band = EdgeBandState();
  final DotLayers _dots = DotLayers(bandSegments);
  final ValueNotifier<int> _tick = ValueNotifier(0);
  late final Ticker _ticker = createTicker(_onTick);
  late final SpringValue _playing = SpringValue(
    vsync: this,
    initial: widget.state.isPlaying ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );
  double _nowMs = 0;
  double _baseMs = 0;
  int _drawn = 0;

  bool get _reduced => MediaQuery.disableAnimationsOf(context);

  NowPlayingTransportSignal? _signal;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final signal = NowPlayingSignalScope.maybeOf(context);
    if (!identical(signal, _signal)) {
      _signal?.lyricLineChanges.removeListener(_onLine);
      _signal = signal;
      signal?.lyricLineChanges.addListener(_onLine);
    }
    if (_reduced) {
      _ticker.stop();
    } else if (_band.bornAtMs < -1e8) {
      _band.enter(_nowMs);
      _run();
    }
  }

  @override
  void didUpdateWidget(_EdgeDots oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.state.songKey != widget.state.songKey && !_reduced) {
      _band.songChange(_nowMs);
      _run();
    }
    if (oldWidget.state.isPlaying != widget.state.isPlaying) _playing.animateTo(widget.state.isPlaying ? 1 : 0);
  }

  void _onLine() => _band.lineChange(_nowMs);

  void _run() {
    if (_ticker.isActive) return;
    _baseMs = _nowMs;
    _ticker.start();
  }

  void _onTick(Duration elapsed) {
    _nowMs = _baseMs + elapsed.inMicroseconds / 1000;
    if (!_band.alive(_nowMs)) _ticker.stop();
    // Every frame through the burst, half of them after it.
    if (_band.bursting(_nowMs) || _drawn++ % 2 == 0) _tick.value++;
  }

  @override
  void dispose() {
    _signal?.lyricLineChanges.removeListener(_onLine);
    _ticker.dispose();
    _playing.dispose();
    _tick.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final palette = ref.watch(playbackThemeProvider.select((t) => t.field))?.argbPalette;
    if (palette == null || _reduced) return const SizedBox.expand();
    return RepaintBoundary(
      child: CustomPaint(size: Size.infinite, painter: _EdgeDotsPainter(this, palette, Theme.of(context).colorScheme)),
    );
  }
}

class _EdgeDotsPainter extends CustomPainter {
  _EdgeDotsPainter(this.s, this.palette, this.scheme) : super(repaint: s._tick);
  final _EdgeDotsState s;
  final List<int> palette;
  final ColorScheme scheme;

  @override
  void paint(Canvas canvas, Size size) {
    if (!s._band.alive(s._nowMs)) return;
    final host = s.widget.host;
    final plan = host.plan;
    if (plan == null) return;
    paintEdgeBand(
      canvas,
      size,
      state: s._band,
      dots: s._dots,
      nowMs: s._nowMs,
      focus: focusBandIn(host.stage.value, reduced: false),
      playing: s._playing.value.clamp(0.0, 1.0),
      cover: plan.focusCover,
      lyrics: Offset(plan.lyricLeft + plan.lyricWidth / 2, (plan.lyricsTop + plan.lyricsBottom) / 2),
      palette: palette,
      primary: scheme.primary,
      dark: scheme.brightness == Brightness.dark,
    );
  }

  @override
  bool shouldRepaint(_EdgeDotsPainter old) => old.scheme != scheme || !listEquals(old.palette, palette);
}
