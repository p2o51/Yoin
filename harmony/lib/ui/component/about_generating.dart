/// The AI About's shared generating → revealed motion (Android ui/component/AboutGenerating.kt):
///
/// - Generating: the text's own footprint is held by shimmering placeholder lines in the generated
///   text's tertiary ink, and the header's mark is the M3 Expressive loading indicator.
/// - Arriving: one top-to-bottom soft front runs down the block (text above rising [AboutMotion.rise],
///   placeholder giving way below), height following on the spatial spring.
/// - Leaving or changing form (failed first try, known-empty): [AboutPresence] folds height on the
///   spatial spring while fading on the effects spring.
/// - Reduced motion: placeholder lines stand still, transitions crossfade with height snapping.
library;

import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter/rendering.dart';

import '../../home/widgets/spring_height.dart';
import '../../nowplaying/nowplaying_strings.dart';
import '../../theme/motion.dart';
import 'ai_service_scope.dart';
import 'expressive/loading_indicator.dart';
import 'spring_cross_fade.dart';

/// Motion constants shared across every AI About surface (Android `AboutMotion`).
abstract final class AboutMotion {
  /// One pass of the light across the placeholder lines.
  static const Duration shimmerSweep = Duration(milliseconds: 1400);

  /// The rest after each pass, so it reads as breathing rather than a progress bar.
  static const Duration shimmerRest = Duration(milliseconds: 450);

  /// Total loop duration (rest + sweep).
  static const Duration shimmerPeriod = Duration(milliseconds: 1850);

  /// The light's band, as a fraction of the block's width.
  static const double shimmerBand = 0.55;

  /// The light leans by this much of its band per unit of height, so lower lines follow a beat behind.
  static const double shimmerLean = 0.6;

  /// Placeholder line resting alpha and shimmer peak alpha (multiplied with ink alpha).
  static const double lineAlpha = 0.16;
  static const double shimmerAlpha = 0.22;

  /// Placeholder bar thickness as a fraction of line height.
  static const double lineThickness = 0.5;

  /// Line lengths in order (the last line of a multi-line block uses [lastLine]).
  static const List<double> lineLengths = <double>[1.0, 0.93, 0.97, 0.9, 0.95, 0.88, 0.96];
  static const double lastLine = 0.58;

  /// How far arriving text rises while revealing (dp).
  static const double rise = 6.0;

  /// Soft front band height (~two lines of body text, dp).
  static const double revealEdge = 44.0;

  /// Critically damped reveal spring (ω = 10 rad/s, stiffness = 100, dampingRatio = 1).
  static final SpringDescription revealSpring = SpringDescription.withDampingRatio(
    mass: 1,
    stiffness: 100,
    ratio: 1,
  );

  /// Initial velocity (progress / sec) so the first line enters while the placeholder lets go.
  static const double revealKick = 3.0;

  /// Maps raw controller value `0..1` over [shimmerPeriod] to sweep phase `0..1` (0 during rest).
  static double shimmerPhaseAt(double raw) {
    final totalMs = shimmerPeriod.inMilliseconds.toDouble();
    final restMs = shimmerRest.inMilliseconds.toDouble();
    final sweepMs = shimmerSweep.inMilliseconds.toDouble();
    final ms = (raw.clamp(0.0, 1.0)) * totalMs;
    if (ms <= restMs) return 0.0;
    return Curves.fastOutSlowIn.transform(((ms - restMs) / sweepMs).clamp(0.0, 1.0));
  }
}

/// Shares one shimmer clock across all [AboutPlaceholderLines] inside [child] (Android `ProvideAboutShimmer`).
class AboutShimmerScope extends StatefulWidget {
  const AboutShimmerScope({super.key, required this.child});

  final Widget child;

  static Animation<double>? maybeOf(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<_AboutShimmerInherited>()?.clock;

  @override
  State<AboutShimmerScope> createState() => _AboutShimmerScopeState();
}

class _AboutShimmerScopeState extends State<AboutShimmerScope> with SingleTickerProviderStateMixin {
  late final AnimationController _clock = AnimationController(vsync: this, duration: AboutMotion.shimmerPeriod);
  bool _reduced = false;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final reduced = MediaQuery.disableAnimationsOf(context);
    _reduced = reduced;
    if (reduced) {
      if (_clock.isAnimating) _clock.stop();
      _clock.value = 0;
    } else if (!_clock.isAnimating) {
      _clock.repeat();
    }
  }

  @override
  void dispose() {
    _clock.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) =>
      _AboutShimmerInherited(clock: _reduced ? null : _clock, child: widget.child);
}

class _AboutShimmerInherited extends InheritedWidget {
  const _AboutShimmerInherited({required this.clock, required super.child});

  final Animation<double>? clock;

  @override
  bool updateShouldNotify(_AboutShimmerInherited old) => old.clock != clock;
}

/// Placeholder bars matching the exact vertical footprint of [lines] lines of [style], in [color] at
/// [AboutMotion.lineAlpha], with a slow leaning light passing across them (Android `AboutPlaceholderLines`).
class AboutPlaceholderLines extends StatefulWidget {
  const AboutPlaceholderLines({
    super.key,
    required this.lines,
    required this.style,
    required this.color,
    this.lengths,
    this.alignEnd = false,
    this.semanticsLabel,
  }) : assert(lines >= 1);

  final int lines;
  final TextStyle? style;
  final Color color;
  final List<double>? lengths;
  final bool alignEnd;
  final String? semanticsLabel;

  @override
  State<AboutPlaceholderLines> createState() => _AboutPlaceholderLinesState();
}

class _AboutPlaceholderLinesState extends State<AboutPlaceholderLines> with SingleTickerProviderStateMixin {
  AnimationController? _ownClock;

  Animation<double>? _resolveClock(BuildContext context) {
    if (MediaQuery.disableAnimationsOf(context)) {
      _ownClock?.stop();
      return null;
    }
    final shared = AboutShimmerScope.maybeOf(context);
    if (shared != null) {
      _ownClock?.stop();
      return shared;
    }
    final own = _ownClock ??= AnimationController(vsync: this, duration: AboutMotion.shimmerPeriod);
    if (!own.isAnimating) own.repeat();
    return own;
  }

  @override
  void dispose() {
    _ownClock?.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final clock = _resolveClock(context);
    final label = widget.semanticsLabel ?? NowPlayingStrings.of(context).aiWriting(AiServiceScope.of(context));
    final direction = Directionality.of(context);
    final alignRight = widget.alignEnd ? direction == TextDirection.ltr : direction == TextDirection.rtl;
    // Invisible lines of the exact real text style set the height to the pixel.
    final sizer = List.filled(widget.lines, '\u200B').join('\n');
    return Semantics(
      label: label,
      child: SizedBox(
        width: double.infinity,
        child: CustomPaint(
          painter: _PlaceholderLinesPainter(
            lines: widget.lines,
            color: widget.color,
            lengths: widget.lengths,
            alignRight: alignRight,
            clock: clock,
          ),
          child: ExcludeSemantics(
            child: Text(
              sizer,
              maxLines: widget.lines,
              style: (widget.style ?? const TextStyle()).copyWith(color: const Color(0x00000000)),
            ),
          ),
        ),
      ),
    );
  }
}

class _PlaceholderLinesPainter extends CustomPainter {
  _PlaceholderLinesPainter({
    required this.lines,
    required this.color,
    required this.lengths,
    required this.alignRight,
    required this.clock,
  }) : super(repaint: clock);

  final int lines;
  final Color color;
  final List<double>? lengths;
  final bool alignRight;
  final Animation<double>? clock;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.width <= 0 || size.height <= 0 || lines <= 0) return;
    final lineHeight = size.height / lines;
    final thickness = lineHeight * AboutMotion.lineThickness;
    final radius = Radius.circular(thickness / 2);
    final path = Path();
    for (var i = 0; i < lines; i++) {
      final share = lengths != null
          ? lengths![i % lengths!.length]
          : (i == lines - 1 && lines > 1
                ? AboutMotion.lastLine
                : AboutMotion.lineLengths[i % AboutMotion.lineLengths.length]);
      final width = size.width * share.clamp(0.0, 1.0);
      final left = alignRight ? size.width - width : 0.0;
      final top = lineHeight * i + (lineHeight - thickness) / 2;
      path.addRRect(RRect.fromRectAndRadius(Rect.fromLTWH(left, top, width, thickness), radius));
    }

    final base = color.withValues(alpha: (color.a * AboutMotion.lineAlpha).clamp(0.0, 1.0));
    canvas.drawPath(path, Paint()..color = base);

    final rawClock = clock;
    if (rawClock == null) return;
    final phase = AboutMotion.shimmerPhaseAt(rawClock.value);
    if (phase <= 0 || phase >= 1) return;

    final band = size.width * AboutMotion.shimmerBand;
    if (band <= 0) return;
    final light = color.withValues(alpha: (color.a * AboutMotion.shimmerAlpha).clamp(0.0, 1.0));
    final travel = size.width + band * 2 + size.height / AboutMotion.shimmerLean;
    final x = -band * 2 - size.height / AboutMotion.shimmerLean + travel * phase;

    final shader = LinearGradient(
      colors: [const Color(0x00000000), light, const Color(0x00000000)],
      begin: Alignment.topLeft,
      end: Alignment.bottomRight,
    ).createShader(Rect.fromLTWH(x, 0, band, band * AboutMotion.shimmerLean));

    canvas
      ..save()
      ..clipPath(path)
      ..drawRect(Offset.zero & size, Paint()..shader = shader)
      ..restore();
  }

  @override
  bool shouldRepaint(_PlaceholderLinesPainter old) =>
      old.lines != lines ||
      old.color != color ||
      old.alignRight != alignRight ||
      old.clock != clock ||
      !_listEquals(old.lengths, lengths);

  static bool _listEquals(List<double>? a, List<double>? b) {
    if (identical(a, b)) return true;
    if (a == null || b == null || a.length != b.length) return false;
    for (var i = 0; i < a.length; i++) {
      if (a[i] != b[i]) return false;
    }
    return true;
  }
}

/// Shared generating → revealed transition (Android `AboutReveal`).
///
/// While [generating] is true, [placeholder] holds the block's footprint. When it becomes false, one
/// soft top-to-bottom front reveals [content] (rising [AboutMotion.rise]) while retiring [placeholder],
/// and height follows on the spatial spring. Regenerating runs the front back up. Content already
/// ready on first mount shows immediately without animating. Reduced motion crossfades and snaps height.
class AboutReveal extends StatefulWidget {
  const AboutReveal({
    super.key,
    required this.generating,
    required this.placeholder,
    required this.content,
    this.alignment = AlignmentDirectional.topStart,
  });

  final bool generating;
  final WidgetBuilder placeholder;
  final WidgetBuilder content;
  final AlignmentGeometry alignment;

  @override
  State<AboutReveal> createState() => _AboutRevealState();
}

class _AboutRevealState extends State<AboutReveal> with SingleTickerProviderStateMixin {
  /// 1 = content fully shown, 0 = placeholder fully shown.
  late final AnimationController _front;
  late bool _contentShown = !widget.generating;
  late bool _placeholderShown = widget.generating;
  int _generation = 0;

  @override
  void initState() {
    super.initState();
    // (not when first read: with reduced motion that is in dispose, too late to make one)
    _front = AnimationController.unbounded(vsync: this, value: widget.generating ? 0.0 : 1.0);
  }

  @override
  void didUpdateWidget(AboutReveal oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.generating == widget.generating) return;
    _runTransition();
  }

  void _runTransition() {
    final token = ++_generation;
    if (MediaQuery.disableAnimationsOf(context)) {
      _front.value = widget.generating ? 0.0 : 1.0;
      setState(() {
        _contentShown = !widget.generating;
        _placeholderShown = widget.generating;
      });
      return;
    }
    if (widget.generating) {
      setState(() => _placeholderShown = true);
      final sim = SpringSimulation(
        AboutMotion.revealSpring,
        _front.value,
        0.0,
        _front.velocity,
        tolerance: const Tolerance(distance: 0.001, velocity: 0.001),
      );
      _front.animateWith(sim).whenCompleteOrCancel(() {
        if (!mounted || token != _generation) return;
        _front.value = 0.0;
        if (widget.generating) setState(() => _contentShown = false);
      });
    } else {
      setState(() => _contentShown = true);
      final sim = SpringSimulation(
        AboutMotion.revealSpring,
        _front.value,
        1.0,
        AboutMotion.revealKick,
        tolerance: const Tolerance(distance: 0.001, velocity: 0.001),
      );
      _front.animateWith(sim).whenCompleteOrCancel(() {
        if (!mounted || token != _generation) return;
        _front.value = 1.0;
        if (!widget.generating) setState(() => _placeholderShown = false);
      });
    }
  }

  @override
  void dispose() {
    _front.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    if (MediaQuery.disableAnimationsOf(context)) {
      return SpringCrossFade(
        fit: StackFit.loose,
        childKey: widget.generating,
        child: widget.generating ? widget.placeholder(context) : widget.content(context),
      );
    }
    return SpringHeight(
      heightKey: (widget.generating, _contentShown, _placeholderShown),
      child: Stack(
        alignment: widget.alignment,
        children: [
          if (_contentShown)
            _AboutRevealMask(front: _front, isContent: true, child: widget.content(context)),
          if (_placeholderShown)
            _AboutRevealMask(front: _front, isContent: false, child: widget.placeholder(context)),
        ],
      ),
    );
  }
}

class _AboutRevealMask extends StatelessWidget {
  const _AboutRevealMask({required this.front, required this.isContent, required this.child});

  final Animation<double> front;
  final bool isContent;
  final Widget child;

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: front,
    child: child,
    builder: (context, child) {
      final p = front.value;
      if (p >= 0.999) return isContent ? child! : const SizedBox.shrink();
      if (p <= 0.001) return isContent ? const SizedBox.shrink() : child!;
      final clamped = p.clamp(0.0, 1.0);
      final Widget shifted = isContent
          ? Transform.translate(offset: Offset(0, (1 - clamped) * AboutMotion.rise), child: child)
          : child!;
      return ShaderMask(
        blendMode: BlendMode.dstIn,
        shaderCallback: (bounds) {
          final h = bounds.height;
          if (h <= 0) {
            return const LinearGradient(colors: [Colors.black, Colors.black]).createShader(bounds);
          }
          const edge = AboutMotion.revealEdge;
          final y = clamped * (h + edge);
          final startFrac = ((y - edge) / h).clamp(0.0, 1.0);
          final endFrac = (y / h).clamp(0.0, 1.0);
          // Account for gradient endpoints outside 0..1 when the soft front enters/exits the box.
          return LinearGradient(
            begin: Alignment(0, -1 + 2 * ((y - edge) / h)),
            end: Alignment(0, -1 + 2 * (y / h)),
            colors: isContent
                ? const [Colors.black, Color(0x00000000)]
                : const [Color(0x00000000), Colors.black],
            stops: startFrac <= endFrac ? const [0.0, 1.0] : const [0.0, 1.0],
          ).createShader(bounds);
        },
        child: shifted,
      );
    },
  );
}

/// Height grow/fold on the spatial spring + opacity fade on the effects spring (Android `aboutPresence`).
///
/// Used for pieces arriving on or folding off a page (e.g., the scrapbook About card when AI starts
/// or when a first try fails). When [visible] turns false and settles, [onGone] fires. At rest
/// (`fraction == 1`), no clipping is applied so tilted scrapbook cards preserve their corners.
class AboutPresence extends StatefulWidget {
  const AboutPresence({
    super.key,
    required this.visible,
    required this.animateEnter,
    required this.child,
    this.onGone,
  });

  final bool visible;
  final bool animateEnter;
  final VoidCallback? onGone;
  final Widget child;

  @override
  State<AboutPresence> createState() => _AboutPresenceState();
}

class _AboutPresenceState extends State<AboutPresence> with TickerProviderStateMixin {
  late final AnimationController _fraction = AnimationController.unbounded(
    vsync: this,
    value: (widget.animateEnter && widget.visible) || !widget.visible ? 0.0 : 1.0,
  );
  late final AnimationController _alpha = AnimationController.unbounded(
    vsync: this,
    value: _fraction.value,
  );
  int _generation = 0;

  @override
  void initState() {
    super.initState();
    if (widget.animateEnter && widget.visible) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _animateTo(1.0);
      });
    }
  }

  @override
  void didUpdateWidget(AboutPresence oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.visible != widget.visible) {
      _animateTo(widget.visible ? 1.0 : 0.0);
    }
  }

  void _animateTo(double target) {
    final token = ++_generation;
    final reduced = MediaQuery.disableAnimationsOf(context);
    final effectsSim = SpringSimulation(
      YoinSprings.defaultEffects,
      _alpha.value,
      target,
      _alpha.velocity,
      tolerance: const Tolerance(distance: 0.001, velocity: 0.001),
    );
    final alphaDone = _alpha.animateWith(effectsSim);
    Future<void> both;
    if (reduced) {
      _fraction.value = target;
      both = alphaDone.orCancel;
    } else {
      final spatialSim = SpringSimulation(
        YoinSprings.standardDefaultSpatial,
        _fraction.value,
        target,
        _fraction.velocity,
        tolerance: const Tolerance(distance: 0.001, velocity: 0.001),
      );
      both = Future.wait([alphaDone.orCancel, _fraction.animateWith(spatialSim).orCancel]).then((_) {});
    }
    both.then(
      (_) {
        if (!mounted || token != _generation) return;
        _fraction.value = target;
        _alpha.value = target;
        if (!widget.visible) widget.onGone?.call();
      },
      onError: (_) {},
    );
  }

  @override
  void dispose() {
    _fraction.dispose();
    _alpha.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: Listenable.merge([_fraction, _alpha]),
    child: widget.child,
    builder: (context, child) {
      final f = _fraction.value.clamp(0.0, 1.0);
      final a = _alpha.value.clamp(0.0, 1.0);
      return Opacity(
        opacity: a,
        child: _AboutPresenceHeight(fraction: f, child: child),
      );
    },
  );
}

class _AboutPresenceHeight extends SingleChildRenderObjectWidget {
  const _AboutPresenceHeight({required this.fraction, super.child});

  final double fraction;

  @override
  RenderObject createRenderObject(BuildContext context) => _RenderAboutPresenceHeight(fraction: fraction);

  @override
  void updateRenderObject(BuildContext context, _RenderAboutPresenceHeight renderObject) {
    renderObject.fraction = fraction;
  }
}

class _RenderAboutPresenceHeight extends RenderProxyBox {
  _RenderAboutPresenceHeight({required double fraction}) : _fraction = fraction;

  double _fraction;
  set fraction(double value) {
    if (_fraction == value) return;
    _fraction = value;
    markNeedsLayout();
  }

  final LayerHandle<ClipRectLayer> _clip = LayerHandle<ClipRectLayer>();

  @override
  void dispose() {
    _clip.layer = null;
    super.dispose();
  }

  @override
  void performLayout() {
    final child = this.child;
    if (child == null) {
      size = constraints.smallest;
      return;
    }
    child.layout(constraints, parentUsesSize: true);
    final h = (child.size.height * _fraction.clamp(0.0, 1.0)).roundToDouble();
    size = constraints.constrain(Size(child.size.width, math.max(0.0, h)));
  }

  @override
  void paint(PaintingContext context, Offset offset) {
    final child = this.child;
    if (child == null) return;
    if (_fraction < 0.999) {
      _clip.layer = context.pushClipRect(
        needsCompositing,
        offset,
        Offset.zero & size,
        super.paint,
        oldLayer: _clip.layer,
      );
    } else {
      _clip.layer = null;
      super.paint(context, offset);
    }
  }
}

/// The header's mark while the AI writes: M3 Expressive loading indicator scaled to [size] in [color],
/// crossfading back to [idle] (typically `YoinSymbols.sparkle`) once done (Android `AboutWorkingMark`).
/// Reduced motion keeps [idle] throughout.
class AboutWorkingMark extends StatelessWidget {
  const AboutWorkingMark({
    super.key,
    required this.working,
    required this.color,
    required this.size,
    required this.idle,
  });

  final bool working;
  final Color color;
  final double size;
  final Widget idle;

  @override
  Widget build(BuildContext context) {
    final reduced = MediaQuery.disableAnimationsOf(context);
    final busy = working && !reduced;
    final indicatorBox = size / LoadingIndicatorDefaults.indeterminateScaleFactor;
    return SizedBox.square(
      dimension: size,
      child: Center(
        child: SpringCrossFade(
          fit: StackFit.loose,
          childKey: busy,
          child: busy
              ? OverflowBox(
                  minWidth: indicatorBox,
                  maxWidth: indicatorBox,
                  minHeight: indicatorBox,
                  maxHeight: indicatorBox,
                  child: ExpressiveLoadingIndicator(size: indicatorBox, contained: false, indicatorColor: color),
                )
              : idle,
        ),
      ),
    );
  }
}
