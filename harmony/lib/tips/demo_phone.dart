/// The tip page's demo phone (Android ui/tips/TipDemoPhone.kt). Its screen is
/// laid out at a real phone's size ([TipTokens.screenWidth] wide) out of the
/// app's own components, then drawn scaled down to the 168 × 300 frame — so
/// every component is the one in the app, at its true proportions. The scale
/// is applied to painting and hit testing alike, so a press lands on
/// whatever is drawn under it.
///
/// A touch dot acts the gesture out on a loop — tap (a ripple), hold (its
/// ring fills), drag, a two-finger pinch — and the phone answers the way the
/// app does. A `wide` phone is a tablet on its side (Expanded width, Home in
/// two columns) for a scene only large screens have. The
/// user's first touch takes the phone over; left alone for
/// [TipTokens.takeoverIdleMs], the demo starts again. It runs only while
/// `playing` (its page is the settled one); reduced motion keeps the phone
/// still but still pressable.
library;

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter/rendering.dart';

import '../nowplaying/haptics.dart';
import '../platform/haptics/haptics_host.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/adaptive/yoin_window_info.dart';
import '../ui/component/corner_mask.dart';

/// The wide frame (Android TipDemoPhone `wide`): a tablet on its side, as tall as a phone is wide is long.
abstract final class DemoWideTokens {
  /// Width over height of the frame (16:10).
  static const double aspect = 10 / 16;

  /// The screen it lays out: Expanded width, tall enough for two columns (≥ 840 × 480).
  static const double screenWidth = 880;
}

/// Where the scene's named parts are, for the demo touch to go to.
class DemoTargets {
  final GlobalKey _root = GlobalKey(debugLabel: 'demo-screen');
  final Map<String, GlobalKey> _parts = {};

  GlobalKey _key(String name) => _parts.putIfAbsent(name, () => GlobalKey(debugLabel: 'demo:$name'));

  /// The point ([fx], [fy]) of part [name] (0..1 across it), moved by
  /// ([dx], [dy]) of the screen's own units, as fractions of the screen.
  /// Null until laid out.
  Offset? fraction(String name, {double fx = 0.5, double fy = 0.5, double dx = 0, double dy = 0}) {
    final screen = _root.currentContext?.findRenderObject();
    final part = _parts[name]?.currentContext?.findRenderObject();
    if (screen is! RenderBox || part is! RenderBox || !screen.attached || !part.attached) return null;
    if (!screen.hasSize || !part.hasSize) return null;
    final origin = part.localToGlobal(Offset.zero, ancestor: screen);
    final w = math.max(screen.size.width, 1.0);
    final h = math.max(screen.size.height, 1.0);
    return Offset((origin.dx + part.size.width * fx + dx) / w, (origin.dy + part.size.height * fy + dy) / h);
  }

  /// As [fraction], for the first element under the screen that [test]
  /// picks (a real component's own key, or a line of text by its words):
  /// the scene needs no hook inside a shared component.
  Offset? fractionWhere(bool Function(Element element) test, {double fx = 0.5, double fy = 0.5, bool last = false}) {
    final screenElement = _root.currentContext;
    final screen = screenElement?.findRenderObject();
    if (screenElement is! Element || screen is! RenderBox || !screen.attached || !screen.hasSize) return null;
    RenderBox? found;
    void visit(Element element) {
      if (found != null && !last) return;
      if (test(element)) {
        final box = element.findRenderObject();
        if (box is RenderBox && box.attached && box.hasSize) {
          found = box;
          return;
        }
      }
      element.visitChildElements(visit);
    }

    screenElement.visitChildElements(visit);
    final part = found;
    if (part == null) return null;
    final origin = part.localToGlobal(Offset.zero, ancestor: screen);
    return Offset(
      (origin.dx + part.size.width * fx) / math.max(screen.size.width, 1.0),
      (origin.dy + part.size.height * fy) / math.max(screen.size.height, 1.0),
    );
  }
}

/// The element of a widget keyed [key].
bool demoKeyed(Element element, Key key) => element.widget.key == key;

/// The element of a line of text reading [words] (Text or RichText).
bool demoText(Element element, String words) {
  final widget = element.widget;
  if (widget is Text) return (widget.data ?? widget.textSpan?.toPlainText()) == words;
  if (widget is RichText) return widget.text.toPlainText() == words;
  return false;
}

class _DemoTargetsScope extends InheritedWidget {
  const _DemoTargetsScope({required this.targets, required super.child});

  final DemoTargets targets;

  @override
  bool updateShouldNotify(_DemoTargetsScope old) => old.targets != targets;
}

/// Names [child] [name] for the demo touch. Outside a demo phone it is just [child].
class DemoTarget extends StatelessWidget {
  const DemoTarget(this.name, {super.key, required this.child});

  final String name;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final targets = context.dependOnInheritedWidgetOfExactType<_DemoTargetsScope>()?.targets;
    if (targets == null) return child;
    return KeyedSubtree(key: targets._key(name), child: child);
  }
}

/// Thrown into a script when the demo stops (the page moved on, the user
/// took the phone, the page closed); the loop swallows it.
class DemoStopped implements Exception {
  const DemoStopped();
}

/// The demo's touch: where it is (fractions of the phone), whether it is
/// down, its ripple and its hold ring. Every step of a script awaits it, and
/// a stopped demo throws [DemoStopped] out of the next step.
class DemoFinger {
  DemoFinger._(TickerProvider vsync, this._targets)
    : x = AnimationController.unbounded(vsync: vsync, value: 0.5),
      y = AnimationController.unbounded(vsync: vsync, value: 0.5),
      alpha = AnimationController(vsync: vsync),
      press = AnimationController.unbounded(vsync: vsync),
      ring = AnimationController(vsync: vsync),
      ripple = AnimationController(vsync: vsync, value: 1),
      x2 = AnimationController.unbounded(vsync: vsync, value: 0.5),
      y2 = AnimationController.unbounded(vsync: vsync, value: 0.5),
      alpha2 = AnimationController(vsync: vsync),
      _dragClock = AnimationController(vsync: vsync);

  final DemoTargets _targets;
  final AnimationController x;
  final AnimationController y;
  final AnimationController alpha;
  final AnimationController press;
  final AnimationController ring;
  final AnimationController ripple;

  /// A second finger (a pinch): where it is and how much it shows.
  final AnimationController x2;
  final AnimationController y2;
  final AnimationController alpha2;

  /// A drag's own clock (not painted).
  final AnimationController _dragClock;

  int _run = 0;
  bool _stopped = true;

  Listenable get listenable => Listenable.merge([x, y, alpha, press, ring, ripple, x2, y2, alpha2]);

  List<AnimationController> get _all => [x, y, alpha, press, ring, ripple, x2, y2, alpha2, _dragClock];

  void _start(int run) {
    _run = run;
    _stopped = false;
  }

  void _stop() {
    _stopped = true;
    _cancelTouch();
    _timer?.cancel();
    final waiting = _waiting;
    _waiting = null;
    if (waiting != null && !waiting.isCompleted) waiting.completeError(const DemoStopped());
    for (final c in _all) {
      c.stop(canceled: true);
    }
    alpha.value = 0;
    alpha2.value = 0;
    press.value = 0;
    ring.value = 0;
    ripple.value = 1;
  }

  void _dispose() {
    for (final c in _all) {
      c.dispose();
    }
  }

  void _check(int run) {
    if (_stopped || run != _run) throw const DemoStopped();
  }

  Future<void> _await(TickerFuture future) async {
    final run = _run;
    try {
      await future.orCancel;
    } on TickerCanceled {
      throw const DemoStopped();
    }
    _check(run);
  }

  Future<void> _spring(AnimationController c, double target) =>
      _await(c.animateWith(SpringSimulation(YoinSprings.defaultSpatial, c.value, target, c.velocity)));

  Future<void> _tween(AnimationController c, double target, int ms, {Curve curve = Curves.easeOut}) => _await(
    c.animateTo(
      target,
      duration: Duration(milliseconds: ms),
      curve: curve,
    ),
  );

  Timer? _timer;
  Completer<void>? _waiting;

  /// Waits [ms]; a stopped demo ends the wait at once (no timer outlives it).
  Future<void> wait(int ms) async {
    final run = _run;
    _check(run);
    final waiting = Completer<void>();
    _waiting = waiting;
    _timer = Timer(Duration(milliseconds: ms), () {
      if (identical(_waiting, waiting)) _waiting = null;
      waiting.complete();
    });
    await waiting.future;
    _check(run);
  }

  /// Where part [name] is (see [DemoTargets.fraction]); the phone's middle until it is laid out.
  Offset at(String name, {double fx = 0.5, double fy = 0.5, double dx = 0, double dy = 0}) =>
      _found(_targets.fraction(name, fx: fx, fy: fy, dx: dx, dy: dy), name);

  /// A part the script names is on the screen (a scene that lost one fails its test, not the user's eye).
  Offset _found(Offset? p, Object what) {
    assert(p != null || _stopped, 'The demo phone has no $what on screen');
    return p ?? const Offset(0.5, 0.5);
  }

  /// Goes to part [name] (the dot appears there when it was gone).
  Future<void> moveTo(String name, {double fx = 0.5, double fy = 0.5, double dx = 0, double dy = 0}) {
    final p = at(name, fx: fx, fy: fy, dx: dx, dy: dy);
    return moveToPoint(p.dx, p.dy);
  }

  /// Goes to the widget keyed [key] (a real component's own key).
  Future<void> moveToKey(Key key, {double fx = 0.5, double fy = 0.5}) async {
    await _reveal(key);
    final p = _found(_targets.fractionWhere((e) => demoKeyed(e, key), fx: fx, fy: fy), key);
    return moveToPoint(p.dx, p.dy);
  }

  /// Scrolls the widget keyed [key] whole into its scroller's view first, as a person would drag a row to reach
  /// it (a split pill's part past a narrow phone's edge, YOI-92). Nothing scrolls when it is already in view.
  Future<void> _reveal(Key key) async {
    Element? found;
    void visit(Element element) {
      if (found != null) return;
      if (demoKeyed(element, key)) {
        found = element;
        return;
      }
      element.visitChildElements(visit);
    }

    final root = _targets._root.currentContext;
    if (root is! Element) return;
    root.visitChildElements(visit);
    final element = found;
    if (element == null) return;
    await Scrollable.ensureVisible(
      element,
      duration: const Duration(milliseconds: 300),
      curve: Curves.easeOutCubic,
      alignmentPolicy: ScrollPositionAlignmentPolicy.keepVisibleAtEnd,
    );
  }

  /// Goes to the first widget [test] picks (a real component by its type).
  Future<void> moveToWhere(bool Function(Widget widget) test, {double fx = 0.5, double fy = 0.5}) {
    final p = _found(_targets.fractionWhere((e) => test(e.widget), fx: fx, fy: fy), 'widget it looks for');
    return moveToPoint(p.dx, p.dy);
  }

  /// The state of the first [T] on the screen (a real component the demo acts on, as a hold would).
  T? stateOf<T extends State>() {
    T? found;
    void visit(Element element) {
      if (found != null) return;
      if (element is StatefulElement && element.state is T) {
        found = element.state as T;
        return;
      }
      element.visitChildElements(visit);
    }

    final root = _targets._root.currentContext;
    if (root is Element) root.visitChildElements(visit);
    return found;
  }

  /// The scroll view inside the first widget [test] picks (a sheet's own list), if it is there.
  ScrollPosition? scrollUnder(bool Function(Widget widget) test) {
    ScrollableState? found;
    void inside(Element element) {
      if (found != null) return;
      if (element is StatefulElement && element.state is ScrollableState) {
        found = element.state as ScrollableState;
        return;
      }
      element.visitChildElements(inside);
    }

    var matched = false;
    void visit(Element element) {
      if (matched) return;
      if (test(element.widget)) {
        matched = true;
        element.visitChildElements(inside);
        return;
      }
      element.visitChildElements(visit);
    }

    final root = _targets._root.currentContext;
    if (root is Element) root.visitChildElements(visit);
    final position = found?.position;
    return position != null && position.hasContentDimensions ? position : null;
  }

  /// Drags from where the dot is up to ([fx], [fy]) over [ms], scrolling [position] by as much as the thumb
  /// travels (to its end at most): a scroll the page's list takes as the user's.
  Future<void> scrollBy(ScrollPosition? position, double fx, double fy, int ms) async {
    final from = position?.pixels ?? 0;
    final screen = _targets._root.currentContext?.findRenderObject();
    final h = screen is RenderBox && screen.hasSize ? screen.size.height : 0.0;
    final travel = (y.value - fy) * h;
    await drag(fx, fy, ms, onProgress: (t) {
      final p = position;
      if (p == null || !p.hasContentDimensions) return;
      p.jumpTo((from + travel * t).clamp(p.minScrollExtent, p.maxScrollExtent));
    });
  }

  /// The first [W] on the screen (a real component the demo reads), if it is there.
  W? widgetOf<W extends Widget>() {
    W? found;
    void visit(Element element) {
      if (found != null) return;
      if (element.widget is W) {
        found = element.widget as W;
        return;
      }
      element.visitChildElements(visit);
    }

    final root = _targets._root.currentContext;
    if (root is Element) root.visitChildElements(visit);
    return found;
  }

  /// The widget keyed [key] on the screen (a real component's own key), if it is there.
  W? widgetKeyed<W extends Widget>(Key key) {
    W? found;
    void visit(Element element) {
      if (found != null) return;
      if (element.widget.key == key && element.widget is W) {
        found = element.widget as W;
        return;
      }
      element.visitChildElements(visit);
    }

    final root = _targets._root.currentContext;
    if (root is Element) root.visitChildElements(visit);
    return found;
  }

  /// Goes to the line of text reading [words] ([last]: the last such line, where a page keeps a second copy
  /// out of sight before it).
  Future<void> moveToText(String words, {double fx = 0.5, double fy = 0.5, bool last = false}) {
    final p = _found(_targets.fractionWhere((e) => demoText(e, words), fx: fx, fy: fy, last: last), '"$words"');
    return moveToPoint(p.dx, p.dy);
  }

  /// Goes to ([fx], [fy]) of the phone, on the spatial spring.
  Future<void> moveToPoint(double fx, double fy) async {
    _check(_run);
    if (alpha.value < 0.05) {
      x.value = fx;
      y.value = fy;
      await _tween(alpha, 1, TipTokens.fingerAppearMs);
    } else {
      await Future.wait([_spring(x, fx), _spring(y, fy)]);
    }
  }

  /// A tap: [action] when the dot is down, then a ripple as it comes up.
  Future<void> tap([VoidCallback? action]) async {
    await _tween(press, 1, TipTokens.fingerTapMs);
    action?.call();
    ripple.value = 0;
    await Future.wait([_tween(ripple, 1, TipTokens.rippleMs), _spring(press, 0)]);
  }

  /// Holds for the long-press timeout (the ring fills — a clock, so linear),
  /// then [action]; [pressed] is told down and up.
  Future<void> hold(VoidCallback action, {ValueChanged<bool>? pressed}) async {
    await _tween(press, 1, TipTokens.fingerHoldPressMs);
    pressed?.call(true);
    ring.value = 0;
    await _tween(ring, 1, TipTokens.holdMs, curve: Curves.linear);
    action();
    ring.value = 0;
    pressed?.call(false);
    await _spring(press, 0);
  }

  /// Down where it is, slides to ([fx], [fy]) over [ms]; [onProgress] gets 0..1 every frame.
  Future<void> drag(double fx, double fy, int ms, {ValueChanged<double>? onProgress, bool release = true}) async {
    await _tween(press, 1, TipTokens.fingerDragPressMs);
    final fromX = x.value;
    final fromY = y.value;
    void step() {
      final t = _dragClock.value;
      x.value = fromX + (fx - fromX) * t;
      y.value = fromY + (fy - fromY) * t;
      onProgress?.call(t);
    }

    _dragClock.value = 0;
    _dragClock.addListener(step);
    try {
      await _tween(_dragClock, 1, ms, curve: Curves.easeInOut);
    } finally {
      _dragClock.removeListener(step);
    }
    if (release) await _spring(press, 0);
  }

  /// Two fingers down around ([cx], [cy]), one above the other [fromGap] apart (a fraction of the screen's
  /// height), closing or opening to [toGap] over [ms]; [onProgress] gets 0..1 every frame. The second finger
  /// lifts after; the first stays where it ends (Android DemoFinger.pinch).
  Future<void> pinch(double cx, double cy, double fromGap, double toGap, int ms, {ValueChanged<double>? onProgress}) async {
    x2.value = cx;
    y2.value = cy + fromGap / 2;
    await Future.wait([_spring(x, cx), _spring(y, cy - fromGap / 2)]);
    if (alpha.value < 0.05) await _tween(alpha, 1, TipTokens.fingerAppearMs);
    await Future.wait([_tween(alpha2, 1, TipTokens.fingerAppearMs), _tween(press, 1, TipTokens.fingerDragPressMs)]);
    void step() {
      final t = _dragClock.value;
      final gap = fromGap + (toGap - fromGap) * t;
      y.value = cy - gap / 2;
      y2.value = cy + gap / 2;
      onProgress?.call(t);
    }

    _dragClock.value = 0;
    _dragClock.addListener(step);
    try {
      await _tween(_dragClock, 1, ms, curve: Curves.easeInOut);
    } finally {
      _dragClock.removeListener(step);
    }
    await Future.wait([_tween(alpha2, 0, TipTokens.liftMs), _spring(press, 0)]);
  }

  /// The real touch the dot is making (a [tapPage] or a [holdPage]), or null.
  int? _touch;
  Offset _touchAt = Offset.zero;
  HapticsHost? _haptics;
  static int _nextPointer = 0x7D00;


  /// Where the dot is, in the window's coordinates.
  Offset? _globalPoint() {
    final screen = _targets._root.currentContext?.findRenderObject();
    if (screen is! RenderBox || !screen.attached || !screen.hasSize) return null;
    return screen.localToGlobal(Offset(screen.size.width * x.value, screen.size.height * y.value));
  }

  int get _viewId {
    final context = _targets._root.currentContext;
    return context == null ? 0 : View.maybeOf(context)?.viewId ?? 0;
  }

  void _send(PointerEvent event) => demoSend(event);

  /// A real touch goes down where the dot is: the page under it sees a finger, as it would the user's. The
  /// phone keeps quiet meanwhile (no haptics from a demo).
  void _touchDown() {
    _cancelTouch();
    final at = _globalPoint();
    if (at == null) return;
    _haptics = YoinHaptics.host;
    YoinHaptics.host = const NoHapticsHost();
    final pointer = _touch = _nextPointer++;
    _touchAt = at;
    _send(PointerDownEvent(pointer: pointer, position: at, viewId: _viewId));
  }

  void _touchUp() {
    final pointer = _touch;
    if (pointer == null) return;
    _touch = null;
    _send(PointerUpEvent(pointer: pointer, position: _touchAt, viewId: _viewId));
    _quiet();
  }

  void _cancelTouch() {
    final pointer = _touch;
    if (pointer == null) return;
    _touch = null;
    _send(PointerCancelEvent(pointer: pointer, position: _touchAt, viewId: _viewId));
    _quiet();
  }

  void _quiet() {
    final haptics = _haptics;
    if (haptics == null) return;
    // After the frame: what the touch set off this frame (a menu opening) stays silent too.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (identical(_haptics, haptics) && _touch == null) {
        YoinHaptics.host = haptics;
        _haptics = null;
      }
    });
  }

  /// A real tap where the dot is: the page's own control answers (a link opens its page, a chip filters),
  /// then [after] if given. Use on the app's real pages; [tap] acts a scene's own state out.
  Future<void> tapPage([VoidCallback? after]) async {
    await _tween(press, 1, TipTokens.fingerTapMs);
    _touchDown();
    _touchUp();
    after?.call();
    ripple.value = 0;
    await Future.wait([_tween(ripple, 1, TipTokens.rippleMs), _spring(press, 0)]);
  }

  /// A real long press where the dot is (the ring fills over the long-press timeout): the page's own
  /// long-press answers.
  Future<void> holdPage() async {
    await _tween(press, 1, TipTokens.fingerHoldPressMs);
    _touchDown();
    ring.value = 0;
    try {
      await _tween(ring, 1, TipTokens.holdMs, curve: Curves.linear);
    } finally {
      _touchUp();
    }
    ring.value = 0;
    await _spring(press, 0);
  }

  /// Comes up after a [drag] with `release: false`.
  Future<void> release() => _spring(press, 0);

  /// Fades away.
  Future<void> lift() => _tween(alpha, 0, TipTokens.liftMs);

  /// Gone at once (it would sit on a sheet that just came up).
  void hide() {
    _check(_run);
    alpha.value = 0;
    alpha2.value = 0;
    press.value = 0;
    ring.value = 0;
    ripple.value = 1;
  }
}

/// How deep the demo is in feeding its own touches to a page (a demo phone's listener leaves those alone).
int _demoSending = 0;

/// Feeds [event] to the window as a touch, marked as the demo's own (never the user's taking the phone).
void demoSend(PointerEvent event) {
  _demoSending++;
  try {
    GestureBinding.instance.handlePointerEvent(event);
  } finally {
    _demoSending--;
  }
}

/// A quiet tap (no dot, no haptics) on the first line of text reading [words] under [root]: a demo setting its
/// page up before it shows (Now Playing turned to its Note page). False when there is no such line.
bool demoTapText(Element root, String words) {
  RenderBox? found;
  void visit(Element element) {
    if (found != null) return;
    if (demoText(element, words)) {
      final box = element.findRenderObject();
      if (box is RenderBox && box.attached && box.hasSize) {
        found = box;
        return;
      }
    }
    element.visitChildElements(visit);
  }

  root.visitChildElements(visit);
  final box = found;
  if (box == null) return false;
  final at = box.localToGlobal(box.size.center(Offset.zero));
  final viewId = View.maybeOf(root)?.viewId ?? 0;
  final haptics = YoinHaptics.host;
  YoinHaptics.host = const NoHapticsHost();
  final pointer = DemoFinger._nextPointer++;
  try {
    demoSend(PointerDownEvent(pointer: pointer, position: at, viewId: viewId));
    demoSend(PointerUpEvent(pointer: pointer, position: at, viewId: viewId));
  } finally {
    YoinHaptics.host = haptics;
  }
  return true;
}

/// A script: plays the gesture once, putting the scene back at rest first.
typedef DemoScript = Future<void> Function(DemoFinger finger);

/// How much bigger than 168 × 300 the phone is drawn in a [window] this size:
/// a tall window (a tablet held upright) gets a bigger phone, the demo being
/// the page's subject; width keeps it to half the window.
double demoPhoneGrow(Size window, {bool tall = false, bool wide = false}) {
  final phoneWidth = wide
      ? TipTokens.phoneHeight
      : tall
      ? TipTokens.phoneHeight * TipTokens.tallAspect
      : TipTokens.phoneWidth;
  return math
      .min(
        window.height * TipTokens.phoneHeightShare / TipTokens.phoneHeight,
        window.width * TipTokens.phoneWidthShare / phoneWidth,
      )
      .clamp(1.0, TipTokens.phoneMaxGrow);
}

/// The phone frame's corner in its screen's own units ([TipTokens.screenWidth]
/// wide, drawn [demoPhoneGrow] times 168 wide): what a screen-corner setting
/// would match on this phone.
double demoPhoneScreenCorner(Size window) =>
    TipTokens.phoneCorner * TipTokens.screenWidth / (TipTokens.phoneWidth * demoPhoneGrow(window));

/// A 168 × 300 phone (larger in a tall window) that plays [script] on a loop
/// while [playing] and the user isn't touching it.
class DemoPhone extends StatefulWidget {
  const DemoPhone({
    super.key,
    required this.playing,
    required this.script,
    required this.child,
    this.tall = false,
    this.wide = false,
    this.screenWidth,
  });

  final bool playing;
  final DemoScript script;

  /// A 20:9 phone as tall as the others (narrower), for a scene whose layout
  /// differs on a 16:9 screen (Now Playing's focus).
  final bool tall;

  /// A tablet on its side (Expanded width, Home in two columns), for a scene only large screens have: 300 wide,
  /// 16:10, its screen laid out [DemoWideTokens.screenWidth] wide.
  final bool wide;

  /// The screen, laid out [TipTokens.screenWidth] wide.
  final Widget child;

  /// Lays the screen out this wide instead (Now Playing's widths come out as
  /// they do on a 20:9 phone, [TipTokens.tallScreenWidth]); the frame keeps its size.
  final double? screenWidth;

  @override
  State<DemoPhone> createState() => _DemoPhoneState();
}

class _DemoPhoneState extends State<DemoPhone> with TickerProviderStateMixin {
  final DemoTargets _targets = DemoTargets();
  late final DemoFinger _finger = DemoFinger._(this, _targets);
  int _run = 0;
  bool _userHas = false;
  bool _reduced = false;
  Timer? _takeover;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final reduced = MediaQuery.disableAnimationsOf(context);
    if (reduced != _reduced) {
      _reduced = reduced;
      _sync();
    }
  }

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _sync();
    });
  }

  @override
  void didUpdateWidget(DemoPhone old) {
    super.didUpdateWidget(old);
    if (old.playing != widget.playing) _sync();
  }

  @override
  void deactivate() {
    // A touch the demo still holds lets go while the page under it is whole (its gestures end on a live tree).
    _finger._cancelTouch();
    super.deactivate();
  }

  @override
  void dispose() {
    _takeover?.cancel();
    _run++;
    _finger._stop();
    _finger._dispose();
    super.dispose();
  }

  bool get _shouldPlay => widget.playing && !_userHas && !_reduced;

  void _sync() {
    final run = ++_run;
    _finger._stop();
    if (_shouldPlay) _loop(run);
  }

  Future<void> _loop(int run) async {
    _finger._start(run);
    try {
      await _finger.wait(TipTokens.startDelayMs);
      while (mounted && run == _run) {
        await widget.script(_finger);
        await _finger.lift();
        await _finger.wait(TipTokens.loopGapMs);
      }
    } on DemoStopped {
      // The demo stepped aside.
    }
  }

  void _onUserDown(PointerDownEvent _) {
    // The demo's own touch on a real page is not the user's.
    if (_demoSending > 0) return;
    if (!_userHas) {
      _userHas = true;
      _sync();
    }
    _takeover?.cancel();
    _takeover = Timer(const Duration(milliseconds: TipTokens.takeoverIdleMs), () {
      if (!mounted) return;
      _userHas = false;
      _sync();
    });
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final phoneWidth = widget.wide
        ? TipTokens.phoneHeight
        : widget.tall
        ? TipTokens.phoneHeight * TipTokens.tallAspect
        : TipTokens.phoneWidth;
    final phoneHeight = widget.wide ? TipTokens.phoneHeight * DemoWideTokens.aspect : TipTokens.phoneHeight;
    final screenWidth =
        widget.screenWidth ??
        (widget.wide
            ? DemoWideTokens.screenWidth
            : widget.tall
            ? TipTokens.tallScreenWidth
            : TipTokens.screenWidth);
    final screenHeight = screenWidth * phoneHeight / phoneWidth;
    final grow = demoPhoneGrow(MediaQuery.sizeOf(context), tall: widget.tall, wide: widget.wide);
    final size = Size(phoneWidth * grow, phoneHeight * grow);
    final corner = BorderRadius.circular(TipTokens.phoneCorner);
    final screen = MediaQuery(
      data: MediaQuery.of(context).copyWith(
        size: Size(screenWidth, screenHeight),
        padding: EdgeInsets.zero,
        viewPadding: EdgeInsets.zero,
        viewInsets: EdgeInsets.zero,
      ),
      child: YoinWindowScope(
        info: YoinWindowInfo(screenWidth, screenHeight),
        child: _DemoTargetsScope(
          targets: _targets,
          child: KeyedSubtree(
            key: _targets._root,
            child: ColoredBox(
              color: colors.surface,
              child: SizedBox(width: screenWidth, height: screenHeight, child: widget.child),
            ),
          ),
        ),
      ),
    );
    return Listener(
      // Watch (never consume) the user's touches: the phone becomes theirs.
      onPointerDown: _onUserDown,
      child: SizedBox.fromSize(
        size: size,
        child: Stack(
          children: [
            // The rounded frame is painted over the square screen, never clipped (CornerMask).
            Positioned.fill(
              child: CornerMask(
                radius: TipTokens.phoneCorner,
                topStart: true,
                topEnd: true,
                bottomStart: true,
                bottomEnd: true,
                fill: colors.surfaceContainerLow,
                child: ColoredBox(
                  color: colors.surface,
                  child: ClipRect(
                    child: FittedBox(
                      fit: BoxFit.fill,
                      alignment: Alignment.topLeft,
                      child: _BringIntoViewBoundary(child: screen),
                    ),
                  ),
                ),
              ),
            ),
            Positioned.fill(
              child: IgnorePointer(
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    borderRadius: corner,
                    border: Border.all(color: colors.outlineVariant, width: TipTokens.phoneBorder),
                  ),
                ),
              ),
            ),
            Positioned.fill(
              child: IgnorePointer(child: CustomPaint(painter: _FingerPainter(_finger, colors.primary, grow))),
            ),
          ],
        ),
      ),
    );
  }
}

/// The phone's screen answers its own "bring into view" asks (Android TipDemoPhone KeepBringIntoViewInside):
/// a part of a demo that shows itself (a card scrolled into the phone, a focused field kept on screen) scrolls
/// what it sits in on the phone, and the ask stops at the phone's edge. Past it, it reached the tip page and
/// the tips' pager, which scrolled to bring the part in: the page slid up, the pager off its tip.
///
/// Two asks travel out of a subtree: [RenderObject.showOnScreen] climbs the render parents (stopped here),
/// and [Scrollable.ensureVisible] asks every enclosing scroll view in turn, each finding the viewport to
/// reveal in through [RenderAbstractViewport.maybeOf] — for a view outside the phone, this boundary, which
/// answers that the part is already where that view is.
class _BringIntoViewBoundary extends SingleChildRenderObjectWidget {
  const _BringIntoViewBoundary({required super.child});

  @override
  RenderObject createRenderObject(BuildContext context) => _RenderBringIntoViewBoundary(context as Element);

  @override
  void updateRenderObject(BuildContext context, _RenderBringIntoViewBoundary renderObject) =>
      renderObject.element = context as Element;
}

class _RenderBringIntoViewBoundary extends RenderProxyBox implements RenderAbstractViewport {
  _RenderBringIntoViewBoundary(this.element);

  /// Where the boundary sits, to find the scroll view outside it that asks.
  Element element;

  @override
  RevealedOffset getOffsetToReveal(RenderObject target, double alignment, {Rect? rect, Axis? axis}) {
    // The scroll view outside the phone asking: it stays where it is.
    final outside = element.mounted ? Scrollable.maybeOf(element, axis: axis) : null;
    final position = outside?.position;
    final here = position != null && position.hasPixels ? position.pixels : 0.0;
    return RevealedOffset(offset: here, rect: rect ?? target.paintBounds);
  }

  @override
  void showOnScreen({RenderObject? descendant, Rect? rect, Duration duration = Duration.zero, Curve curve = Curves.ease}) {
    // The phone's own scroll views have done their part on the way up; nothing outside moves for it.
  }
}

class _FingerPainter extends CustomPainter {
  _FingerPainter(this.finger, this.color, this.grow) : super(repaint: finger.listenable);

  final DemoFinger finger;
  final Color color;
  final double grow;

  @override
  void paint(Canvas canvas, Size size) {
    final a = finger.alpha.value.clamp(0.0, 1.0);
    if (a <= 0) return;
    final c = Offset(size.width * finger.x.value, size.height * finger.y.value);
    final r = TipTokens.fingerRadius * grow;
    final down = finger.press.value;
    final shrink = 1 - TipTokens.fingerPressShrink * down;
    canvas.drawCircle(c, r * shrink, Paint()..color = color.withValues(alpha: 0.22 * a));
    canvas.drawCircle(c, r * TipTokens.fingerDot * shrink, Paint()..color = color.withValues(alpha: 0.9 * a));
    final ripple = finger.ripple.value;
    if (ripple < 1) {
      canvas.drawCircle(
        c,
        r * (1 + ripple * TipTokens.rippleSpread),
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = TipTokens.rippleStroke
          ..color = color.withValues(alpha: (1 - ripple) * 0.5 * a),
      );
    }
    final a2 = finger.alpha2.value.clamp(0.0, 1.0);
    if (a2 > 0) {
      final c2 = Offset(size.width * finger.x2.value, size.height * finger.y2.value);
      canvas.drawCircle(c2, r * shrink, Paint()..color = color.withValues(alpha: 0.22 * a2));
      canvas.drawCircle(c2, r * TipTokens.fingerDot * shrink, Paint()..color = color.withValues(alpha: 0.9 * a2));
    }
    final ring = finger.ring.value;
    if (ring > 0) {
      canvas.drawArc(
        Rect.fromCircle(center: c, radius: r * TipTokens.ringRadius),
        -math.pi / 2,
        2 * math.pi * ring,
        false,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = TipTokens.ringStroke
          ..strokeCap = StrokeCap.round
          ..color = color.withValues(alpha: a),
      );
    }
  }

  @override
  bool shouldRepaint(_FingerPainter old) => old.finger != finger || old.color != color || old.grow != grow;
}
