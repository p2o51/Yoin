/// What the page of an opened Inbox picture is put together from (YOI-226;
/// Android InboxImageScreen.kt's helpers and InboxWallState.kt's springs):
/// numbers on their springs, parts placed by them without being built again, keys and icons.
library;

import 'dart:math' as math;

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/semantics.dart';
import 'package:flutter/services.dart';

import '../../nowplaying/haptics.dart';
import '../../theme/motion.dart';
import '../../theme/tokens.dart';
import '../../ui/brand/service_logos.dart' show parseSvgPath;
import '../../ui/component/yoin_loading_indicator.dart';

/// The page's springs (Android `rememberInboxSprings`): [place] what moves, [quick] what answers a finger, [close]
/// what goes, [fade] colours. [reduced]: everything is there at once.
abstract final class ImageSprings {
  static final place = YoinSprings.defaultSpatial;
  static final quick = YoinSprings.fastSpatial;
  static final close = YoinSprings.of(MotionTokens.standardFastSpatial);
  static final fade = YoinSprings.of(MotionTokens.expressiveSlowEffects);
  static final effects = YoinSprings.defaultEffects;

  static bool reducedIn(BuildContext context) => MediaQuery.maybeDisableAnimationsOf(context) ?? false;
}

/// [inner], begun [wait] seconds late.
class _Later extends Simulation {
  _Later(this.inner, this.wait);

  final Simulation inner;
  final double wait;

  @override
  double x(double time) => inner.x(math.max(0, time - wait));

  @override
  double dx(double time) => time < wait ? 0 : inner.dx(time - wait);

  @override
  bool isDone(double time) => time >= wait && inner.isDone(time - wait);
}

/// A number on its way ([SpringValue] whose end can be waited for, and which may begin late).
final class Moving {
  Moving(TickerProvider vsync, double value)
    : target = value,
      _c = AnimationController.unbounded(vsync: vsync, value: value);

  final AnimationController _c;
  double target;

  Animation<double> get animation => _c;
  double get value => _c.value;
  double get velocity => _c.velocity;
  bool get moves => _c.isAnimating;

  /// 0 … 1 of it.
  double get share => value.clamp(0.0, 1.0);

  /// Springs to [to]; done (true) once it is there, false when something else took it over.
  Future<bool> go(double to, SpringDescription spring, {double wait = 0, double? velocity}) {
    if (to == target && !_c.isAnimating && _c.value == to) return SynchronousFuture(true);
    if (to == target && _c.isAnimating && velocity == null) return _under ?? SynchronousFuture(true);
    target = to;
    final sim = SpringSimulation(
      spring,
      _c.value,
      to,
      velocity ?? _c.velocity,
      tolerance: const Tolerance(distance: 0.0005, velocity: 0.001),
    );
    return _run(wait > 0 ? _Later(sim, wait) : sim, to);
  }

  Future<bool>? _under;

  Future<bool> _run(Simulation sim, double? end) {
    final run = _c.animateWith(sim).orCancel.then((_) {
      if (end != null) _c.value = end;
      return true;
    }, onError: (Object _) => false);
    return _under = run;
  }

  /// Let go: on by itself as [sim] has it.
  Future<bool> run(Simulation sim, double end) {
    target = end;
    return _run(sim, null);
  }

  void snap(double to) {
    target = to;
    _c.value = to;
  }

  /// To [to] on [spring], or there at once.
  Future<bool> to(double to, SpringDescription spring, {required bool reduced, double wait = 0}) {
    if (!reduced) return go(to, spring, wait: wait);
    if (_c.isAnimating || value != to) snap(to);
    target = to;
    return SynchronousFuture(true);
  }

  void dispose() => _c.dispose();
}

/// Tells its listeners when one of [parts] moves, but not while the page is being built or laid out: what is built then
/// reads the new numbers anyway.
class MovingParts extends ChangeNotifier {
  MovingParts(this.parts) {
    for (final p in parts) {
      p.animation.addListener(_moved);
    }
  }

  final List<Moving> parts;

  void _moved() {
    if (SchedulerBinding.instance.schedulerPhase != SchedulerPhase.persistentCallbacks) notifyListeners();
  }

  @override
  void dispose() {
    for (final p in parts) {
      p.dispose();
    }
    super.dispose();
  }
}

/// [child] exactly at [rect], read again whenever [live] moves: only layout and drawing run then. For a [Stack].
class LiveAt extends StatelessWidget {
  const LiveAt({super.key, required this.live, required this.rect, required this.child});

  final Listenable live;
  final Rect Function() rect;
  final Widget child;

  @override
  Widget build(BuildContext context) => Positioned.fill(
    child: CustomSingleChildLayout(delegate: _AtDelegate(live, rect), child: child),
  );
}

class _AtDelegate extends SingleChildLayoutDelegate {
  _AtDelegate(Listenable live, this.rect) : super(relayout: live);

  final Rect Function() rect;

  @override
  BoxConstraints getConstraintsForChild(BoxConstraints constraints) {
    final r = rect();
    return BoxConstraints.tightFor(width: math.max(0, r.width), height: math.max(0, r.height));
  }

  @override
  Offset getPositionForChild(Size size, Size childSize) => rect().topLeft;

  @override
  bool shouldRelayout(_AtDelegate old) => true;
}

/// A value on its spring as it changes: [up] towards a larger one, [down] towards a smaller.
class Sprung extends StatefulWidget {
  const Sprung({
    super.key,
    required this.value,
    required this.builder,
    this.up,
    this.down,
    this.from,
    this.wait = 0,
    this.child,
  });

  /// 1 while [shown] (Android `rememberArrival`): it springs in and goes quietly.
  // ignore: prefer_const_constructors_in_immutables
  Sprung.arrival({
    Key? key,
    required bool shown,
    required ValueWidgetBuilder<double> builder,
    double? from,
    Widget? child,
  }) : this(key: key, value: shown ? 1 : 0, builder: builder, from: from, child: child);

  final double value;
  final SpringDescription? up;
  final SpringDescription? down;

  /// Where it begins; null: at [value].
  final double? from;

  /// Seconds before its first way.
  final double wait;
  final ValueWidgetBuilder<double> builder;
  final Widget? child;

  @override
  State<Sprung> createState() => _SprungState();
}

class _SprungState extends State<Sprung> with SingleTickerProviderStateMixin {
  late final Moving _v = Moving(this, widget.from ?? widget.value);
  bool _begun = false;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_begun) return;
    _begun = true;
    _go(widget.wait);
  }

  void _go([double wait = 0]) => _v.to(
    widget.value,
    widget.value >= _v.value ? (widget.up ?? ImageSprings.quick) : (widget.down ?? ImageSprings.close),
    reduced: ImageSprings.reducedIn(context),
    wait: wait,
  );

  @override
  void didUpdateWidget(Sprung old) {
    super.didUpdateWidget(old);
    if (old.value != widget.value) _go();
  }

  @override
  void dispose() {
    _v.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _v.animation,
    child: widget.child,
    builder: (context, child) => widget.builder(context, _v.value, child),
  );
}

/// A colour on its way to the next.
class SprungColor extends StatefulWidget {
  const SprungColor({super.key, required this.color, required this.builder});

  final Color color;
  final Widget Function(BuildContext context, Color color) builder;

  @override
  State<SprungColor> createState() => _SprungColorState();
}

class _SprungColorState extends State<SprungColor> with SingleTickerProviderStateMixin {
  late final Moving _way = Moving(this, 1);
  late Color _from = widget.color;

  Color get _now => Color.lerp(_from, widget.color, _way.share)!;

  @override
  void didUpdateWidget(SprungColor old) {
    super.didUpdateWidget(old);
    if (old.color == widget.color) return;
    _from = Color.lerp(_from, old.color, _way.share)!;
    _way.snap(0);
    _way.to(1, ImageSprings.effects, reduced: ImageSprings.reducedIn(context));
  }

  @override
  void dispose() {
    _way.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) =>
      AnimatedBuilder(animation: _way.animation, builder: (context, _) => widget.builder(context, _now));
}

/// What is pressed on the page without being asked for first: the prototype's quiet primary.
Color imageQuiet(ColorScheme scheme) =>
    Color.lerp(scheme.surfaceContainerLow, scheme.primaryContainer, scheme.brightness == Brightness.dark ? .34 : .6)!;

/// The primary as it is on a light page: a picture is as light or dark as it is, whatever the theme.
Color onPicture(ColorScheme scheme) => scheme.brightness == Brightness.dark ? scheme.inversePrimary : scheme.primary;

/// 0 until [from], 1 from [to] on, smoothly between.
double step(double from, double to, double at) {
  final t = ((at - from) / (to - from)).clamp(0.0, 1.0);
  return t * t * (3 - 2 * t);
}

double mix(double a, double b, double t) => a + (b - a) * t;

/// Something to tap: pressed it gives way ([builder] is told how far, 0 … 1); Enter, Space and a screen reader press it too.
class ImageTap extends StatefulWidget {
  const ImageTap({
    super.key,
    required this.onTap,
    required this.builder,
    this.label,
    this.value,
    this.hint,
    this.onLongPress,
    this.longPressHint,
    this.haptic = YoinHaptics.click,
    this.selected,
    this.toggled,
    this.actions = const {},
    this.excludeChild = true,
    this.onPress,
    this.focusRadius = 32,
  });

  /// Null: it can't be pressed.
  final VoidCallback? onTap;
  final VoidCallback? onLongPress;
  final Widget Function(BuildContext context, double press) builder;

  /// What it is called; null: its own words say it.
  final String? label;
  final String? value;
  final String? hint;
  final String? longPressHint;
  final VoidCallback haptic;
  final bool? selected;
  final bool? toggled;
  final Map<CustomSemanticsAction, VoidCallback> actions;

  /// With a [label], the words in it aren't read again.
  final bool excludeChild;

  /// How far it is pressed, for what stands beside it.
  final ValueChanged<double>? onPress;
  final double focusRadius;

  @override
  State<ImageTap> createState() => _ImageTapState();
}

class _ImageTapState extends State<ImageTap> with SingleTickerProviderStateMixin {
  late final Moving _press = Moving(this, 0);
  bool _focused = false;

  @override
  void initState() {
    super.initState();
    _press.animation.addListener(() => widget.onPress?.call(_press.value));
  }

  @override
  void dispose() {
    _press.dispose();
    super.dispose();
  }

  void _down(bool down) =>
      _press.to(down && widget.onTap != null ? 1 : 0, ImageSprings.quick, reduced: ImageSprings.reducedIn(context));

  void _tap() {
    widget.haptic();
    widget.onTap?.call();
  }

  void _hold() {
    YoinHaptics.longPress();
    widget.onLongPress?.call();
  }

  @override
  Widget build(BuildContext context) {
    final on = widget.onTap != null;
    final holds = on && widget.onLongPress != null;
    final label = widget.label;
    return Semantics(
      container: true,
      button: true,
      enabled: on,
      label: label,
      value: widget.value,
      selected: widget.selected,
      toggled: widget.toggled,
      onTapHint: widget.hint,
      onLongPressHint: holds ? widget.longPressHint : null,
      onTap: on ? _tap : null,
      onLongPress: holds ? _hold : null,
      customSemanticsActions: widget.actions.isEmpty ? null : widget.actions,
      child: FocusableActionDetector(
        enabled: on,
        mouseCursor: on ? SystemMouseCursors.click : MouseCursor.defer,
        shortcuts: const {
          SingleActivator(LogicalKeyboardKey.enter): ActivateIntent(),
          SingleActivator(LogicalKeyboardKey.space): ActivateIntent(),
        },
        actions: {
          ActivateIntent: CallbackAction<ActivateIntent>(
            onInvoke: (_) {
              _tap();
              return null;
            },
          ),
        },
        onShowFocusHighlight: (v) => setState(() => _focused = v),
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          excludeFromSemantics: true,
          onTapDown: on ? (_) => _down(true) : null,
          onTapUp: on ? (_) => _down(false) : null,
          onTapCancel: on ? () => _down(false) : null,
          onTap: on ? _tap : null,
          onLongPress: holds ? _hold : null,
          onSecondaryTap: holds ? widget.onLongPress : null,
          child: DecoratedBox(
            position: DecorationPosition.foreground,
            decoration: BoxDecoration(
              borderRadius: BorderRadius.circular(widget.focusRadius),
              border: _focused ? Border.all(color: Theme.of(context).colorScheme.primary, width: 2) : null,
            ),
            child: ExcludeSemantics(
              excluding: label != null && widget.excludeChild,
              child: AnimatedBuilder(
                animation: _press.animation,
                builder: (context, _) => widget.builder(context, _press.share),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// The corners of a key in a row of them (Android `KeyShape`): round at the row's ends, small between, softer pressed.
BorderRadius keyCorners(BuildContext context, {required bool first, required bool last, double press = 0}) {
  final small = Radius.circular(mix(8, 24, press));
  const round = Radius.circular(32);
  return BorderRadiusDirectional.horizontal(
    start: first ? round : small,
    end: last ? round : small,
  ).resolve(Directionality.of(context));
}

/// An icon of the page: the family's, or one of its own drawn in the same line (Android AddPanelSymbols.kt).
@immutable
final class ImageMark {
  const ImageMark(IconData this.icon) : _paths = null, mirrored = false;
  const ImageMark._(List<String> this._paths, {this.mirrored = false}) : icon = null;

  final IconData? icon;
  final List<String>? _paths;

  /// Points along the line: the other way where that runs from the right.
  final bool mirrored;

  static const _corners =
      'M4 8.5 L4 7 C4 5.343 5.343 4 7 4 L8.5 4 M15.5 4 L17 4 C18.657 4 20 5.343 20 7 L20 8.5 '
      'M8.5 20 L7 20 C5.343 20 4 18.657 4 17 L4 15.5';

  /// 分词: a word between the corners of what is being looked at.
  static const words = ImageMark._([
    _corners,
    'M20 15.5 L20 17 C20 18.657 18.657 20 17 20 L15.5 20',
    'M8.5 9 L15.5 9',
    'M12 9 L12 15.5',
  ]);

  static const next = ImageMark._(['M4.5 12 L19.25 12', 'M13.4 6.15 L19.25 12 L13.4 17.85'], mirrored: true);

  /// The words chosen go into the list under them.
  static const down = ImageMark._(['M12 4.5 L12 19.25', 'M17.85 13.4 L12 19.25 L6.15 13.4']);

  /// 换一首: one goes, another comes.
  static const swap = ImageMark._([
    'M4.75 8.25 L19.25 8.25',
    'M8.5 4.5 L4.75 8.25 L8.5 12',
    'M4.75 15.75 L19.25 15.75',
    'M15.5 12 L19.25 15.75 L15.5 19.5',
  ]);

  static final _drawn = <ImageMark, Path>{};
  Path get _path => _drawn.putIfAbsent(this, () {
    final path = Path();
    for (final p in _paths!) {
      path.addPath(parseSvgPath(p), Offset.zero);
    }
    return path;
  });
}

class ImageMarkView extends StatelessWidget {
  const ImageMarkView(this.mark, {super.key, required this.color, this.size = 24});

  final ImageMark mark;
  final Color color;
  final double size;

  @override
  Widget build(BuildContext context) {
    if (mark.icon case final icon?) return Icon(icon, size: size, color: color);
    return CustomPaint(
      size: Size.square(size),
      painter: _MarkPainter(mark, color, mark.mirrored && Directionality.of(context) == TextDirection.rtl),
    );
  }
}

class _MarkPainter extends CustomPainter {
  const _MarkPainter(this.mark, this.color, this.flipped);

  final ImageMark mark;
  final Color color;
  final bool flipped;

  @override
  void paint(Canvas canvas, Size size) {
    canvas.save();
    if (flipped) {
      canvas
        ..translate(size.width, 0)
        ..scale(-1, 1);
    }
    canvas
      ..scale(size.width / 24, size.height / 24)
      ..drawPath(
        mark._path,
        Paint()
          ..color = color
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1.5
          ..strokeCap = StrokeCap.round
          ..strokeJoin = StrokeJoin.round,
      )
      ..restore();
  }

  @override
  bool shouldRepaint(_MarkPainter old) => old.mark != mark || old.color != color || old.flipped != flipped;
}

/// An icon that springs up as it becomes another.
class PoppingMark extends StatefulWidget {
  const PoppingMark(this.mark, {super.key, required this.color, this.size = 24});

  final ImageMark mark;
  final Color color;
  final double size;

  @override
  State<PoppingMark> createState() => _PoppingMarkState();
}

class _PoppingMarkState extends State<PoppingMark> with SingleTickerProviderStateMixin {
  late final Moving _pop = Moving(this, 1);

  @override
  void didUpdateWidget(PoppingMark old) {
    super.didUpdateWidget(old);
    if (old.mark == widget.mark || (old.mark.icon != null && old.mark.icon == widget.mark.icon)) return;
    if (ImageSprings.reducedIn(context)) return;
    _pop.snap(.45);
    _pop.go(1, ImageSprings.quick);
  }

  @override
  void dispose() {
    _pop.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => ScaleTransition(
    scale: _pop.animation,
    child: ImageMarkView(widget.mark, color: widget.color, size: widget.size),
  );
}

/// What is still on its way: one shape turning into the next (Android `AddLoader`).
class ImageLoader extends StatelessWidget {
  const ImageLoader({super.key, required this.size});

  final double size;

  @override
  Widget build(BuildContext context) => ExcludeSemantics(child: YoinLoadingIndicator(size: size, contained: false));
}

/// The two round keys over the picture, and what is like them.
class ImageRoundButton extends StatelessWidget {
  const ImageRoundButton({super.key, required this.icon, required this.label, required this.onTap, this.shown = true});

  final IconData icon;
  final String label;
  final VoidCallback onTap;
  final bool shown;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Sprung.arrival(
      shown: shown,
      builder: (context, there, _) => !shown && there < .01
          ? const SizedBox.shrink()
          : ExcludeSemantics(
              excluding: !shown,
              child: ImageTap(
                label: label,
                onTap: shown ? onTap : null,
                builder: (context, press) => Transform.scale(
                  scale: math.max(0, there * (1 - .08 * press)),
                  child: DecoratedBox(
                    decoration: BoxDecoration(color: scheme.surfaceContainerHigh, shape: BoxShape.circle),
                    child: Center(child: Icon(icon, size: 24, color: scheme.onSurface)),
                  ),
                ),
              ),
            ),
    );
  }
}

/// 1 as [beat] comes and on its way back to 0: asked for again, it is here already.
class Stirring extends StatefulWidget {
  const Stirring({super.key, required this.beat, required this.by, required this.child});

  /// The beat's number when it is this one's; null: it isn't. What came before this was built has done so.
  final int? beat;

  /// How much smaller it gets.
  final double by;
  final Widget child;

  @override
  State<Stirring> createState() => _StirringState();
}

class _StirringState extends State<Stirring> with SingleTickerProviderStateMixin {
  late final Moving _v = Moving(this, 0);
  late int _seen = widget.beat ?? 0;

  @override
  void didUpdateWidget(Stirring old) {
    super.didUpdateWidget(old);
    final beat = widget.beat;
    if (beat == null || beat <= _seen) return;
    _seen = beat;
    if (!ImageSprings.reducedIn(context)) stirOnce(_v);
  }

  @override
  void dispose() {
    _v.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _v.animation,
    child: widget.child,
    builder: (context, child) => Transform.scale(scale: 1 - widget.by * _v.value, child: child),
  );
}

/// There and back.
Future<void> stirOnce(Moving value) async {
  if (await value.go(1, ImageSprings.quick)) await value.go(0, ImageSprings.place);
}

/// How high a line of [style] is, with the listener's type size.
double lineOf(BuildContext context, TextStyle? style) =>
    MediaQuery.textScalerOf(context).scale(style?.fontSize ?? 14) * (style?.height ?? 1.3);

/// Pieces side by side that scroll when there are more: a new one opens between the others, one that goes closes up.
/// The first is what came last, so that comes in sight when it changes.
class ComingRow extends StatefulWidget {
  const ComingRow({
    super.key,
    required this.pieces,
    this.gap = 8,
    this.padding = EdgeInsets.zero,
    this.beat,
    this.clip = Clip.hardEdge,
  });

  final List<(String, Widget)> pieces;
  final double gap;
  final EdgeInsets padding;

  /// Asked for again: that one is brought in sight.
  final ImageRowBeat? beat;
  final Clip clip;

  @override
  State<ComingRow> createState() => _ComingRowState();
}

typedef ImageRowBeat = ({String key, int n});

class _Piece {
  _Piece(this.id, this.child, {required this.appears});

  final String id;
  final key = GlobalKey();
  Widget child;
  final bool appears;
  bool leaving = false;
}

class _ComingRowState extends State<ComingRow> {
  final _scroll = ScrollController();
  late List<_Piece> _pieces = [for (final (id, child) in widget.pieces) _Piece(id, child, appears: false)];

  @override
  void didUpdateWidget(ComingRow old) {
    super.didUpdateWidget(old);
    final before = _pieces;
    final here = {
      for (final p in before)
        if (!p.leaving) p.id: p,
    };
    final next = [for (final (id, child) in widget.pieces) (here[id] ?? _Piece(id, child, appears: true))..child = child];
    // Those on their way out stay behind the one they stood behind.
    _Piece? after;
    for (final p in before) {
      if (!next.contains(p)) {
        p.leaving = true;
        next.insert(after == null ? 0 : next.indexOf(after) + 1, p);
      }
      after = p;
    }
    _pieces = next;
    final reduced = ImageSprings.reducedIn(context);
    if (widget.pieces.firstOrNull?.$1 != old.pieces.firstOrNull?.$1 && _scroll.hasClients && _scroll.offset > 0) {
      final front = before.where((p) => !p.leaving).firstOrNull;
      if (front?.id != widget.pieces.firstOrNull?.$1) _to(0, reduced);
    }
    final beat = widget.beat;
    if (beat != null && beat.n > (old.beat?.n ?? 0)) {
      final at = _pieces.where((p) => !p.leaving && p.id == beat.key).firstOrNull?.key.currentContext;
      if (at != null) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (!at.mounted) return;
          Scrollable.ensureVisible(
            at,
            duration: reduced ? Duration.zero : const Duration(milliseconds: 320),
            curve: Curves.easeOutCubic,
            alignmentPolicy: ScrollPositionAlignmentPolicy.explicit,
          );
        });
      }
    }
  }

  void _to(double offset, bool reduced) => WidgetsBinding.instance.addPostFrameCallback((_) {
    if (!mounted || !_scroll.hasClients) return;
    if (reduced) return _scroll.jumpTo(offset);
    _scroll.animateTo(offset, duration: const Duration(milliseconds: 320), curve: Curves.easeOutCubic);
  });

  @override
  void dispose() {
    _scroll.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => SingleChildScrollView(
    controller: _scroll,
    scrollDirection: Axis.horizontal,
    clipBehavior: widget.clip,
    padding: widget.padding,
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (final p in _pieces)
          _Coming(
            key: p.key,
            appears: p.appears,
            leaving: p.leaving,
            gap: widget.gap,
            onGone: () {
              if (mounted && p.leaving) setState(() => _pieces.remove(p));
            },
            child: p.child,
          ),
      ],
    ),
  );
}

class _Coming extends StatefulWidget {
  const _Coming({
    super.key,
    required this.appears,
    required this.leaving,
    required this.gap,
    required this.onGone,
    required this.child,
  });

  final bool appears;
  final bool leaving;
  final double gap;
  final VoidCallback onGone;
  final Widget child;

  @override
  State<_Coming> createState() => _ComingState();
}

class _ComingState extends State<_Coming> with SingleTickerProviderStateMixin {
  late final Moving _v = Moving(this, widget.appears ? 0 : 1);
  bool? _there;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _go();
  }

  @override
  void didUpdateWidget(_Coming old) {
    super.didUpdateWidget(old);
    _go();
  }

  void _go() {
    final there = !widget.leaving;
    if (_there == there) return;
    _there = there;
    final spring = there ? ImageSprings.place : ImageSprings.close;
    _v.to(there ? 1 : 0, spring, reduced: ImageSprings.reducedIn(context)).then((done) {
      if (!done || there || !mounted) return;
      // At once: the row is still being built.
      WidgetsBinding.instance.addPostFrameCallback((_) => widget.onGone());
      WidgetsBinding.instance.scheduleFrame();
    });
  }

  @override
  void dispose() {
    _v.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _v.animation,
    child: IgnorePointer(
      ignoring: widget.leaving,
      child: ExcludeSemantics(excluding: widget.leaving, child: widget.child),
    ),
    builder: (context, child) => Align(
      alignment: AlignmentDirectional.centerStart,
      widthFactor: math.max(0, _v.value),
      child: Opacity(
        opacity: _v.share,
        child: Padding(padding: EdgeInsetsDirectional.only(end: widget.gap), child: child),
      ),
    ),
  );
}
