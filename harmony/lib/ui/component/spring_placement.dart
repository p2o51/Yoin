import 'package:flutter/rendering.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/widgets.dart';

import '../../theme/motion.dart';

/// Rows that travel to their new places (Compose `Modifier.animateItem`'s placementSpec): when [orderKey] changes, each
/// [SpringPlaced] below that is laid out somewhere else springs there from where it was shown. Nothing else moves
/// them: a scroll, a resize or a row growing under the finger passes 1:1. Reduced motion places them at once.
///
/// Works in any layout (a column, a lazy list, lanes), as long as the rows keep their keys and their parent; with
/// [acrossParents], a row built again under another parent (a grid's tile that changes line) travels too, by its key.
class SpringPlacement extends StatefulWidget {
  const SpringPlacement({super.key, required this.orderKey, this.acrossParents = false, required this.child});

  /// The arrangement's identity: the rows' ids in order, a sort mode, a filter. Compared with `==`.
  final Object? orderKey;
  final bool acrossParents;
  final Widget child;

  @override
  State<SpringPlacement> createState() => _SpringPlacementState();
}

class _SpringPlacementState extends State<SpringPlacement> {
  final _rows = <_SpringPlacedState>{};

  /// The frame the order changes in: a row first built now is new to the list, not scrolled into it.
  bool _reordering = false;

  /// With [SpringPlacement.acrossParents], where each row was shown, for the one that takes its key this frame.
  final _shownAt = <Key, Offset>{};

  RenderBox? get _box => context.findRenderObject() as RenderBox?;

  @override
  void didUpdateWidget(SpringPlacement old) {
    super.didUpdateWidget(old);
    if (old.orderKey == widget.orderKey || (MediaQuery.maybeDisableAnimationsOf(context) ?? false)) return;
    final box = _box;
    if (box == null || !box.hasSize) return;
    _reordering = true;
    // Still the last frame's layout: where every row is shown now.
    for (final row in _rows) {
      final at = row._capture(box);
      if (at != null && widget.acrossParents) _shownAt[row.widget.key!] = at;
    }
    // A row built but out of sight doesn't paint this frame: it must not carry its old place into a later scroll.
    SchedulerBinding.instance.addPostFrameCallback((_) {
      _reordering = false;
      _shownAt.clear();
      for (final row in _rows) {
        row._forget();
      }
    });
  }

  @override
  Widget build(BuildContext context) => _PlacementScope(
    state: this,
    child: RepaintBoundary(child: widget.child),
  );
}

class _PlacementScope extends InheritedWidget {
  const _PlacementScope({required this.state, required super.child});
  final _SpringPlacementState state;

  @override
  bool updateShouldNotify(_PlacementScope old) => old.state != state;
}

/// One keyed row of the nearest [SpringPlacement]; without one it is just its child.
class SpringPlaced extends StatefulWidget {
  const SpringPlaced({required super.key, required this.child, this.fadeIn = false});

  final Widget child;

  /// A row the new order brings fades in where it lands (animateItem's fadeInSpec), under the ones still on their
  /// way. For lists whose rows have no way in of their own.
  final bool fadeIn;

  @override
  State<SpringPlaced> createState() => _SpringPlacedState();
}

class _SpringPlacedState extends State<SpringPlaced> with TickerProviderStateMixin {
  late final SpringValue _dx = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
  late final SpringValue _dy = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
  late final SpringValue _alpha = SpringValue(vsync: this, initial: 1, spring: YoinSprings.defaultEffects);
  _SpringPlacementState? _scope;
  bool _placed = false;

  @override
  void initState() {
    super.initState();
    // Eagerly: a lazy field first read in dispose() would build a ticker on a dead element.
    _dx;
    _dy;
    _alpha;
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final scope = context.dependOnInheritedWidgetOfExactType<_PlacementScope>()?.state;
    if (!_placed && widget.fadeIn && (scope?._reordering ?? false)) {
      _alpha.snapTo(0);
      _alpha.animateTo(1);
    }
    _placed = true;
    if (identical(scope, _scope)) return;
    _scope?._rows.remove(this);
    _scope = scope?.._rows.add(this);
  }

  Offset? _capture(RenderBox scope) {
    final box = context.findRenderObject();
    return box is _RenderPlaced && box.attached && box.hasSize ? box.capture(scope) : null;
  }

  /// Built this frame in the place of a row with its key under another parent: where that one was shown.
  (RenderBox, Offset)? _inherited() {
    final scope = _scope;
    final box = scope?._box;
    final at = scope != null && scope._reordering ? scope._shownAt[widget.key!] : null;
    return box == null || at == null ? null : (box, at);
  }

  void _forget() {
    if (context.findRenderObject() case final _RenderPlaced box) box._from = null;
  }

  void _seed(Offset gap) {
    if (!mounted) return;
    _dx.snapTo(gap.dx);
    _dy.snapTo(gap.dy);
    _dx.animateTo(0);
    _dy.animateTo(0);
  }

  @override
  void dispose() {
    _scope?._rows.remove(this);
    _dx.dispose();
    _dy.dispose();
    _alpha.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => _PlacedBox(
    dx: _dx.animation,
    dy: _dy.animation,
    onSeed: _seed,
    inherited: _inherited,
    child: widget.fadeIn ? FadeTransition(opacity: _alpha.animation, child: widget.child) : widget.child,
  );
}

class _PlacedBox extends SingleChildRenderObjectWidget {
  const _PlacedBox({
    required this.dx,
    required this.dy,
    required this.onSeed,
    required this.inherited,
    super.child,
  });

  final Animation<double> dx;
  final Animation<double> dy;
  final ValueChanged<Offset> onSeed;
  final (RenderBox, Offset)? Function() inherited;

  @override
  RenderObject createRenderObject(BuildContext context) {
    final box = _RenderPlaced(dx, dy, onSeed);
    if (inherited() case (final scope, final at)) {
      box
        .._scope = scope
        .._from = at;
    }
    return box;
  }
}

class _RenderPlaced extends RenderProxyBox {
  _RenderPlaced(this._dx, this._dy, this._onSeed);

  final Animation<double> _dx;
  final Animation<double> _dy;
  final ValueChanged<Offset> _onSeed;

  RenderBox? _scope;

  /// Where the row was shown when the order changed, in the scope.
  Offset? _from;

  /// A gap found while painting, used until the springs have been set to it after the frame.
  Offset? _pending;

  Offset get _shift => _pending ?? Offset(_dx.value, _dy.value);

  Offset capture(RenderBox scope) {
    _scope = scope;
    markNeedsPaint();
    return _from = localToGlobal(Offset.zero, ancestor: scope) + _shift;
  }

  @override
  void attach(PipelineOwner owner) {
    super.attach(owner);
    _dx.addListener(markNeedsPaint);
    _dy.addListener(markNeedsPaint);
  }

  @override
  void detach() {
    _dx.removeListener(markNeedsPaint);
    _dy.removeListener(markNeedsPaint);
    _from = null;
    super.detach();
  }

  void _resolve() {
    final from = _from;
    final scope = _scope;
    _from = null;
    if (from == null || scope == null || !scope.attached) return;
    // A row holding this one goes first (behind a repaint boundary, this one may paint before it).
    for (var node = parent; node != null && node != scope; node = node.parent) {
      if (node is _RenderPlaced) node._resolve();
    }
    var gap = from - localToGlobal(Offset.zero, ancestor: scope);
    // A row from far off comes in from just past the edge, not across the whole list.
    final reach = scope.size.height;
    gap = Offset(gap.dx, gap.dy.clamp(-reach, reach));
    // Still where it was heading: the springs under way keep their speed.
    if ((gap - _shift).distance < 0.5) return;
    _pending = gap;
    SchedulerBinding.instance.addPostFrameCallback((_) {
      if (_pending != gap) return;
      _pending = null;
      _onSeed(gap);
    });
  }

  @override
  void paint(PaintingContext context, Offset offset) {
    _resolve();
    super.paint(context, offset + _shift);
  }

  @override
  void applyPaintTransform(RenderBox child, Matrix4 transform) {
    final shift = _shift;
    transform.translateByDouble(shift.dx, shift.dy, 0, 1);
  }

  @override
  bool hitTest(BoxHitTestResult result, {required Offset position}) =>
      // A row under way is touched where it is drawn.
      hitTestChildren(result, position: position);

  @override
  bool hitTestChildren(BoxHitTestResult result, {required Offset position}) => result.addWithPaintOffset(
    offset: _shift,
    position: position,
    hitTest: (result, transformed) => child?.hitTest(result, position: transformed) ?? false,
  );
}
