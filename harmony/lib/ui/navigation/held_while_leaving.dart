import 'package:flutter/rendering.dart';
import 'package:flutter/widgets.dart';

import '../../desktop/desktop_layout.dart' show DesktopShellScope;
import '../../nowplaying/overlay_controller.dart' show NowPlayingHostWindowScope;
import '../adaptive/yoin_window_info.dart';

/// A page of the desktop shell's stage keeps the layout it was last shown in while it is [leaving] (fading out, or
/// covered by the page above). The stage takes its new width as the change begins: the Library filling the content
/// area has no rail beside it, every other page has. Without this the page on its way out re-tiered and re-flowed
/// under the fade (owner 2026-12-23: Home flashed a second layout on the way to the Library).
///
/// Coming back, it is laid out at the width it will rest at while the stage still grows to it: the Library's covers
/// don't change columns as the rail closes beside them.
///
/// Outside the desktop shell it is just its child.
class HeldWhileLeaving extends StatefulWidget {
  const HeldWhileLeaving({super.key, required this.leaving, required this.child});

  final bool leaving;
  final Widget child;

  @override
  State<HeldWhileLeaving> createState() => _HeldWhileLeavingState();
}

class _HeldWhileLeavingState extends State<HeldWhileLeaving> {
  YoinWindowInfo? _info;
  YoinWindowInfo? _host;

  @override
  Widget build(BuildContext context) {
    final info = YoinWindowInfo.of(context);
    final host = NowPlayingHostWindowScope.of(context);
    final held = widget.leaving && _info != null && DesktopShellScope.of(context);
    if (!held) {
      _info = info;
      _host = host;
    }
    return NowPlayingHostWindowScope(
      window: _host!,
      child: YoinWindowScope(
        info: _info!,
        child: _HeldSize(held: held, restingWidth: _info!.width, child: widget.child),
      ),
    );
  }
}

class _HeldSize extends SingleChildRenderObjectWidget {
  const _HeldSize({required this.held, required this.restingWidth, super.child});

  final bool held;
  final double restingWidth;

  @override
  RenderObject createRenderObject(BuildContext context) => _RenderHeldSize(held, restingWidth);

  @override
  void updateRenderObject(BuildContext context, _RenderHeldSize renderObject) => renderObject
    ..held = held
    ..restingWidth = restingWidth;
}

/// Lays its child out at the size it had when [held] began, then at [restingWidth] until the stage is as wide, from
/// the page's top left (the stage clips the rest).
class _RenderHeldSize extends RenderProxyBox {
  _RenderHeldSize(this._held, this._restingWidth);

  Size? _last;
  bool _arriving = false;

  double _restingWidth;
  set restingWidth(double value) {
    if (value == _restingWidth) return;
    _restingWidth = value;
    if (_arriving) markNeedsLayout();
  }

  bool _held;
  set held(bool value) {
    if (value == _held) return;
    _held = value;
    _arriving = !value;
    markNeedsLayout();
  }

  @override
  void performLayout() {
    final last = _last;
    if (_held && last != null && constraints.hasBoundedWidth && constraints.hasBoundedHeight) {
      child?.layout(BoxConstraints.tight(last));
      size = constraints.biggest;
      return;
    }
    _arriving = _arriving && constraints.hasTightWidth && constraints.maxWidth < _restingWidth;
    if (_arriving) {
      child?.layout(constraints.copyWith(minWidth: _restingWidth, maxWidth: _restingWidth), parentUsesSize: true);
      size = constraints.biggest;
      _last = child?.size ?? size;
      return;
    }
    super.performLayout();
    _last = size;
  }
}
