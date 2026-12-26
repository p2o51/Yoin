import 'package:flutter/rendering.dart';
import 'package:flutter/widgets.dart';

import 'focus_ink_host.dart';
import 'interact.dart';

/// The taps on the ink, over the player's own widgets: a line, the pool, the cover. The transport and the title keep
/// theirs while they show; a drag goes on to whatever encloses the player (it is pulled down as ever). Screen readers
/// go to the widgets underneath.
class FocusInkTaps extends StatefulWidget {
  const FocusInkTaps({
    super.key,
    required this.host,
    required this.hidden,
    required this.onCoverTap,
    required this.onCoverMenu,
    required this.onLike,
    required this.onSeek,
  });

  final FocusInkHost host;

  /// The controls are gone.
  final bool Function() hidden;
  final VoidCallback onCoverTap;

  /// Told from where: what encloses the player is above this widget, not above the one that made it.
  final ValueChanged<BuildContext> onCoverMenu;

  /// Null: this song can't be a favourite, and a single tap needn't wait for a second.
  final VoidCallback? onLike;
  final ValueChanged<int> onSeek;

  @override
  State<FocusInkTaps> createState() => _FocusInkTapsState();
}

class _FocusInkTapsState extends State<FocusInkTaps> {
  bool _wasHidden = false;
  Offset _at = Offset.zero;

  FocusInkHost get _host => widget.host;

  /// On the cover, and not on words that run over it.
  bool _onCover(Offset at) =>
      _host.settled &&
      (_host.onCover?.call(at) ?? false) &&
      !_onKeys(at) &&
      !(_host.lineAt?.call(at)?.onText ?? false);

  /// On the transport or the title, while they take their own taps.
  bool _onKeys(Offset at) {
    final plan = _host.plan;
    if (plan == null || widget.hidden()) return false;
    return _host.keysAt?.call(at) ?? false;
  }

  bool _onInk(Offset at) => _host.settled && !_onKeys(at);

  void _tap() {
    final line = _host.lineAt?.call(_at);
    // (a finger that just missed a key does nothing; it is no tap on the pool either)
    if (line == null && !_wasHidden && (_host.keysAt?.call(_at, near: true) ?? false)) return;
    final action = focusTapAction(
      stageProgress: _host.stage.value,
      poolActive: _host.poolActive.value,
      onControls: false,
      onCover: false,
      onColumn: _host.onColumn?.call(_at) ?? false,
      controlsShown: _wasHidden ? 0 : 1,
      line: line,
    );
    switch (action) {
      case FocusTapAction.seek:
        _host.seekRequest = line;
        widget.onSeek(line!.startMs);
      case FocusTapAction.summon:
        _host.summonRequest = _at;
      case FocusTapAction.stir:
        _host.stirRequest = _at;
      case FocusTapAction.pass || FocusTapAction.none:
        return;
    }
    _host.wake();
  }

  @override
  Widget build(BuildContext context) {
    final like = widget.onLike;
    return Listener(
      // (before the player's own listener wakes the controls)
      onPointerDown: (e) {
        _wasHidden = widget.hidden();
        _at = e.localPosition;
      },
      child: Stack(
        fit: StackFit.expand,
        children: [
          _Where(
            at: _onInk,
            child: GestureDetector(
              key: const ValueKey('np-ink-taps'),
              behavior: HitTestBehavior.opaque,
              excludeFromSemantics: true,
              onTap: _tap,
            ),
          ),
          _Where(
            at: _onCover,
            child: GestureDetector(
              key: const ValueKey('np-ink-cover'),
              behavior: HitTestBehavior.opaque,
              excludeFromSemantics: true,
              onTap: widget.onCoverTap,
              onDoubleTap: like == null
                  ? null
                  : () {
                      _host.likeRequest = _at;
                      _host.wake();
                      like();
                    },
              onLongPress: () => widget.onCoverMenu(context),
              onSecondaryTap: () => widget.onCoverMenu(context),
            ),
          ),
        ],
      ),
    );
  }
}

/// [child], there for a pointer only [at] the places it is asked for.
class _Where extends SingleChildRenderObjectWidget {
  const _Where({required this.at, required Widget super.child});
  final bool Function(Offset at) at;

  @override
  RenderObject createRenderObject(BuildContext context) => _RenderWhere(at);

  @override
  void updateRenderObject(BuildContext context, _RenderWhere renderObject) => renderObject.at = at;
}

class _RenderWhere extends RenderProxyBox {
  _RenderWhere(this.at);
  bool Function(Offset at) at;

  @override
  bool hitTest(BoxHitTestResult result, {required Offset position}) =>
      size.contains(position) && at(position) && super.hitTest(result, position: position);
}
