import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';

import '../theme/motion.dart';
import '../theme/tokens.dart';

/// A desktop hover tooltip naming a control and its optional keyboard shortcut
/// (desktopApp `Common.kt` `Tip` / `TipBubble`): inverse surface bubble with
/// the action label on the left and each key of [shortcut] as a light keycap
/// on the right. Appears after [DesktopShellTokens.tipDelayMs] of hover, or
/// immediately within [DesktopShellTokens.tipWarmMs] of the previous tip hiding;
/// hides on pointer exit, press, or scroll. Respects
/// [MediaQuery.disableAnimationsOf].
class DesktopTip extends StatefulWidget {
  const DesktopTip({
    super.key,
    required this.label,
    this.shortcut,
    this.above = false,
    this.enabled = true,
    required this.child,
  });

  final String label;

  /// Space-separated key chord (e.g. `'Ctrl L'`, `'Ctrl Alt S'`, `'Ctrl ⇧ P'`),
  /// rendered as individual light keycaps on the right.
  final String? shortcut;

  /// Prefer placing the bubble above the target when room allows.
  final bool above;

  /// When false, keeps [child] mounted without showing the bubble.
  final bool enabled;

  final Widget child;

  /// Resets the shared tooltip warmth timestamp (for deterministic tests).
  @visibleForTesting
  static void resetWarmthForTest() => _DesktopTipWarmth.hiddenAtMs = 0;

  @override
  State<DesktopTip> createState() => _DesktopTipState();
}

abstract final class _DesktopTipWarmth {
  static int hiddenAtMs = 0;
}

class _DesktopTipState extends State<DesktopTip> {
  final OverlayPortalController _portal = OverlayPortalController();
  Timer? _delay;
  bool _hovering = false;
  bool _shown = false;
  Rect _anchorRect = Rect.zero;

  @override
  void didUpdateWidget(DesktopTip oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (!widget.enabled && _shown) {
      _hide(recordWarmth: false);
    } else if (widget.enabled && !oldWidget.enabled && _hovering) {
      _scheduleShow();
    }
  }

  @override
  void dispose() {
    _delay?.cancel();
    super.dispose();
  }

  void _onEnter(PointerEnterEvent _) {
    _hovering = true;
    if (widget.enabled) _scheduleShow();
  }

  void _onExit(PointerExitEvent _) {
    _hovering = false;
    _hide(recordWarmth: true);
  }

  void _onDismissPointer() {
    _hovering = false;
    _hide(recordWarmth: false);
  }

  void _scheduleShow() {
    _delay?.cancel();
    if (_shown) return;
    final now = DateTime.now().millisecondsSinceEpoch;
    final warm = now - _DesktopTipWarmth.hiddenAtMs < DesktopShellTokens.tipWarmMs;
    if (warm) {
      _showNow();
    } else {
      _delay = Timer(const Duration(milliseconds: DesktopShellTokens.tipDelayMs), _showNow);
    }
  }

  void _showNow() {
    _delay?.cancel();
    if (!mounted || !_hovering || !widget.enabled) return;
    final box = context.findRenderObject() as RenderBox?;
    final overlay = Overlay.maybeOf(context)?.context.findRenderObject() as RenderBox?;
    if (box == null || !box.hasSize || overlay == null) return;
    final topLeft = box.localToGlobal(Offset.zero, ancestor: overlay);
    _anchorRect = topLeft & box.size;
    _shown = true;
    _portal.show();
    setState(() {});
  }

  void _hide({required bool recordWarmth}) {
    _delay?.cancel();
    if (!_shown) return;
    if (recordWarmth) {
      _DesktopTipWarmth.hiddenAtMs = DateTime.now().millisecondsSinceEpoch;
    }
    _shown = false;
    if (_portal.isShowing) _portal.hide();
    if (mounted) setState(() {});
  }

  @override
  Widget build(BuildContext context) => OverlayPortal(
    controller: _portal,
    overlayChildBuilder: (context) => IgnorePointer(
      child: CustomSingleChildLayout(
        delegate: _DesktopTipLayoutDelegate(
          anchor: _anchorRect,
          above: widget.above,
          gap: DesktopShellTokens.tipGap,
          edgeInset: DesktopShellTokens.tipEdgeInset,
        ),
        child: DesktopTipBubble(label: widget.label, shortcut: widget.shortcut),
      ),
    ),
    child: MouseRegion(
      onEnter: _onEnter,
      onExit: _onExit,
      child: Listener(
        behavior: HitTestBehavior.translucent,
        onPointerDown: (_) => _onDismissPointer(),
        onPointerSignal: (_) => _onDismissPointer(),
        child: widget.child,
      ),
    ),
  );
}

class _DesktopTipLayoutDelegate extends SingleChildLayoutDelegate {
  const _DesktopTipLayoutDelegate({
    required this.anchor,
    required this.above,
    required this.gap,
    required this.edgeInset,
  });

  final Rect anchor;
  final bool above;
  final double gap;
  final double edgeInset;

  @override
  BoxConstraints getConstraintsForChild(BoxConstraints constraints) => constraints.loosen();

  @override
  Offset getPositionForChild(Size size, Size childSize) {
    final maxX = math.max(edgeInset, size.width - childSize.width - edgeInset);
    final x = (anchor.center.dx - childSize.width / 2).clamp(edgeInset, maxX);
    final up = anchor.top - gap - childSize.height;
    final down = anchor.bottom + gap;
    final double rawY;
    if (above) {
      rawY = up >= edgeInset ? up : down;
    } else {
      rawY = down + childSize.height <= size.height - edgeInset ? down : up;
    }
    final maxY = math.max(edgeInset, size.height - childSize.height - edgeInset);
    return Offset(x, rawY.clamp(edgeInset, maxY));
  }

  @override
  bool shouldRelayout(_DesktopTipLayoutDelegate oldDelegate) =>
      anchor != oldDelegate.anchor || above != oldDelegate.above || gap != oldDelegate.gap;
}

/// The tooltip bubble itself: [label] on the left, optional [shortcut] split
/// into light keycaps on the right (desktopApp `Common.kt` `TipBubble`).
class DesktopTipBubble extends StatefulWidget {
  const DesktopTipBubble({super.key, required this.label, this.shortcut});

  final String label;
  final String? shortcut;

  @override
  State<DesktopTipBubble> createState() => _DesktopTipBubbleState();
}

class _DesktopTipBubbleState extends State<DesktopTipBubble> with SingleTickerProviderStateMixin {
  late final SpringValue _shown = SpringValue(vsync: this, initial: 0, spring: YoinSprings.fastSpatial);
  bool _started = false;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_started) return;
    _started = true;
    if (MediaQuery.disableAnimationsOf(context)) {
      _shown.snapTo(1);
    } else {
      _shown.animateTo(1);
    }
  }

  @override
  void dispose() {
    _shown.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final reduced = MediaQuery.disableAnimationsOf(context);
    final keys = widget.shortcut?.trim().split(RegExp(r'\s+')).where((k) => k.isNotEmpty).toList() ?? const <String>[];
    final bubble = ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: DesktopShellTokens.tipMaxWidth),
      child: Material(
        key: const ValueKey('desktop-tip-bubble'),
        color: colors.inverseSurface,
        elevation: DesktopShellTokens.tipElevation,
        borderRadius: BorderRadius.circular(DesktopShellTokens.tipRadius),
        clipBehavior: Clip.antiAlias,
        child: Padding(
          padding: const EdgeInsetsDirectional.only(
            start: DesktopShellTokens.tipPaddingStart,
            end: DesktopShellTokens.tipPaddingEnd,
            top: DesktopShellTokens.tipPaddingVertical,
            bottom: DesktopShellTokens.tipPaddingVertical,
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Flexible(
                child: Text(
                  widget.label,
                  style: theme.textTheme.labelMedium!.copyWith(color: colors.onInverseSurface),
                ),
              ),
              if (keys.isNotEmpty) ...[
                const SizedBox(width: DesktopShellTokens.tipKeysGap),
                Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    for (var i = 0; i < keys.length; i++) ...[
                      if (i > 0) const SizedBox(width: DesktopShellTokens.tipKeyCapGap),
                      DesktopTipKeyCap(keys[i]),
                    ],
                  ],
                ),
              ],
            ],
          ),
        ),
      ),
    );
    if (reduced) return bubble;
    return AnimatedBuilder(
      animation: _shown.animation,
      builder: (context, child) {
        final v = _shown.value;
        final alpha = v.clamp(0.0, 1.0);
        final scale = DesktopShellTokens.tipScaleFrom + (1 - DesktopShellTokens.tipScaleFrom) * v;
        return Opacity(
          opacity: alpha,
          child: Transform.translate(
            offset: Offset(0, (1 - v) * DesktopShellTokens.tipRise),
            child: Transform.scale(scale: scale, child: child),
          ),
        );
      },
      child: bubble,
    );
  }
}

/// One light keycap inside [DesktopTipBubble].
class DesktopTipKeyCap extends StatelessWidget {
  const DesktopTipKeyCap(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return Container(
      height: DesktopShellTokens.tipKeyCapMin,
      constraints: const BoxConstraints(minWidth: DesktopShellTokens.tipKeyCapMin),
      padding: const EdgeInsets.symmetric(horizontal: DesktopShellTokens.tipKeyCapPadding),
      decoration: BoxDecoration(
        color: colors.onInverseSurface.withValues(alpha: DesktopShellTokens.tipKeyCapAlpha),
        borderRadius: BorderRadius.circular(DesktopShellTokens.tipKeyCapRadius),
      ),
      alignment: Alignment.center,
      child: Text(
        text,
        style: theme.textTheme.labelSmall!.copyWith(
          color: colors.onInverseSurface,
          fontWeight: FontWeight.w600,
          fontVariations: const [FontVariation.weight(600)],
        ),
      ),
    );
  }
}
