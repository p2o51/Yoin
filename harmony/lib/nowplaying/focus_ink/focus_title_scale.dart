import 'package:flutter/rendering.dart';
import 'package:flutter/widgets.dart';

/// The song title drawn [scale] of its size (Android FocusTitleType.kt): laid out at its own size with the room that
/// leaves it, so its letters only grow or shrink and its line never breaks anew on the way.
class FocusTitleScale extends SingleChildRenderObjectWidget {
  const FocusTitleScale({super.key, required this.scale, required Widget super.child});
  final double scale;

  @override
  RenderObject createRenderObject(BuildContext context) => _RenderTitleScale(scale);

  @override
  void updateRenderObject(BuildContext context, RenderObject renderObject) =>
      (renderObject as _RenderTitleScale).scale = scale;
}

class _RenderTitleScale extends RenderProxyBox {
  _RenderTitleScale(this._scale);

  double _scale;
  set scale(double value) {
    if (value == _scale) return;
    _scale = value;
    markNeedsLayout();
  }

  Matrix4 get _transform => Matrix4.diagonal3Values(_scale, _scale, 1);

  BoxConstraints _inside(BoxConstraints c) =>
      BoxConstraints(maxWidth: c.maxWidth / _scale, maxHeight: c.maxHeight / _scale);

  @override
  Size computeDryLayout(BoxConstraints constraints) =>
      constraints.constrain(child!.getDryLayout(_inside(constraints)) * _scale);

  @override
  double computeMinIntrinsicWidth(double height) => super.computeMinIntrinsicWidth(height / _scale) * _scale;
  @override
  double computeMaxIntrinsicWidth(double height) => super.computeMaxIntrinsicWidth(height / _scale) * _scale;
  @override
  double computeMinIntrinsicHeight(double width) => super.computeMinIntrinsicHeight(width / _scale) * _scale;
  @override
  double computeMaxIntrinsicHeight(double width) => super.computeMaxIntrinsicHeight(width / _scale) * _scale;

  @override
  double? computeDistanceToActualBaseline(TextBaseline baseline) {
    final at = super.computeDistanceToActualBaseline(baseline);
    return at == null ? null : at * _scale;
  }

  @override
  void performLayout() {
    child!.layout(_inside(constraints), parentUsesSize: true);
    size = constraints.constrain(child!.size * _scale);
  }

  @override
  void paint(PaintingContext context, Offset offset) {
    if (_scale == 1) {
      layer = null;
      super.paint(context, offset);
      return;
    }
    layer = context.pushTransform(
      needsCompositing,
      offset,
      _transform,
      super.paint,
      oldLayer: layer is TransformLayer ? layer as TransformLayer? : null,
    );
  }

  @override
  void applyPaintTransform(RenderObject child, Matrix4 transform) => transform.multiply(_transform);

  @override
  bool hitTestChildren(BoxHitTestResult result, {required Offset position}) => result.addWithPaintTransform(
    transform: _transform,
    position: position,
    hitTest: (result, position) => child!.hitTest(result, position: position),
  );
}
