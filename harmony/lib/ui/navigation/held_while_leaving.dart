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
        child: _HeldSize(held: held, child: widget.child),
      ),
    );
  }
}

class _HeldSize extends SingleChildRenderObjectWidget {
  const _HeldSize({required this.held, super.child});

  final bool held;

  @override
  RenderObject createRenderObject(BuildContext context) => _RenderHeldSize(held);

  @override
  void updateRenderObject(BuildContext context, _RenderHeldSize renderObject) => renderObject.held = held;
}

/// Lays its child out at the size it had when [held] began, from the page's top left (the stage clips the rest).
class _RenderHeldSize extends RenderProxyBox {
  _RenderHeldSize(this._held);

  Size? _last;

  bool _held;
  set held(bool value) {
    if (value == _held) return;
    _held = value;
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
    super.performLayout();
    _last = size;
  }
}
