import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../theme/motion.dart';
import '../theme/tokens.dart';
import 'desktop_layout.dart';

/// The tints of the desktop shell's surfaces (prototype V1, Android DesktopShellColors): every one
/// takes the playing cover's hue, none is grey.
@immutable
final class DesktopShellColors {
  const DesktopShellColors({required this.window, required this.room, required this.stageTop, required this.stageMid});

  factory DesktopShellColors.of(ColorScheme scheme) {
    final dark = scheme.brightness == Brightness.dark;
    Color mix(Color a, Color b, double t) => Color.lerp(a, b, t)!;
    return dark
        ? DesktopShellColors(
            window: mix(scheme.surfaceContainerLowest, scheme.primary, 0.05),
            room: mix(scheme.surfaceContainerLow, scheme.primary, 0.06),
            stageTop: mix(scheme.surfaceContainerLow, scheme.primary, 0.14),
            stageMid: mix(scheme.surfaceContainerLow, scheme.primary, 0.04),
          )
        : DesktopShellColors(
            window: mix(scheme.surfaceContainerHigh, scheme.primary, 0.08),
            room: mix(scheme.surfaceContainerLowest, scheme.primaryContainer, 0.30),
            stageTop: mix(scheme.surfaceContainerLowest, scheme.primaryContainer, 0.70),
            stageMid: scheme.surfaceContainerLowest,
          );
  }

  final Color window;
  final Color room;
  final Color stageTop;
  final Color stageMid;

  Gradient get stageGradient => LinearGradient(
    begin: Alignment.topCenter,
    end: Alignment.bottomCenter,
    colors: [stageTop, stageMid, stageMid],
    stops: const [0, 0.5, 1],
  );
}

/// The desktop shell's frame (Android DesktopShellScaffold): the title row (in the caption strip where
/// the window has one), the rail, the stage, the optional Now Playing panel and the playback bar, with
/// full-window Focus over the rooms. It only places things; every slot is the app's own content.
///
/// The panel opens and closes on one spatial spring, read in layout only: the stage gives up exactly the
/// width the panel takes, frame by frame. [stage] gets the stage's size at rest (the panel's target), so
/// pages re-tier once when the panel starts to move, never mid-spring.
///
/// In Focus the bar stays over the room and fades away after [DesktopShellTokens.focusIdleMs] without
/// pointer movement; any movement brings it back.
class DesktopShellFrame extends StatefulWidget {
  const DesktopShellFrame({
    super.key,
    required this.panelOpen,
    required this.focusOpen,
    required this.railExpanded,
    required this.titleRow,
    required this.rail,
    required this.stage,
    required this.panel,
    required this.focus,
    required this.bar,
    this.captionHeight = 0,
    this.captionButtonsCentre,
    this.captionEndInset = 0,
  });

  final bool panelOpen;
  final bool focusOpen;
  final bool railExpanded;

  /// The title row, given the room the window's caption buttons leave it.
  final Widget Function(BuildContext context, EdgeInsets captionInsets) titleRow;
  final Widget Function(BuildContext context, bool expanded) rail;
  final Widget Function(BuildContext context, Size restingSize) stage;
  final Widget panel;
  final Widget focus;
  final Widget bar;

  /// The window's caption strip (HarmonyOS 2-in-1 / free window: `yoin/window`), 0 without one.
  final double captionHeight;

  /// The window buttons' centre line from the top (vp): the title row centres on it. Null: the strip's middle.
  final double? captionButtonsCentre;

  /// How much of the strip's end the system's window buttons take.
  final double captionEndInset;

  @override
  State<DesktopShellFrame> createState() => _DesktopShellFrameState();
}

class _DesktopShellFrameState extends State<DesktopShellFrame> with TickerProviderStateMixin {
  late final SpringValue _panel = SpringValue(
    vsync: this,
    initial: widget.panelOpen ? 1 : 0,
    spring: YoinSprings.standardDefaultSpatial,
  );
  late final SpringValue _rail = SpringValue(
    vsync: this,
    initial: DesktopShellTokens.railWidth,
    spring: YoinSprings.standardDefaultSpatial,
  );
  late final SpringValue _focus = SpringValue(
    vsync: this,
    initial: widget.focusOpen ? 1 : 0,
    spring: YoinSprings.standardDefaultSpatial,
  );

  /// The bar's alpha: down to 0 while Focus rests (slow effects), back on any movement.
  late final SpringValue _barAlpha = SpringValue(
    vsync: this,
    initial: 1,
    spring: YoinSprings.of(MotionTokens.expressiveSlowEffects),
  );
  Timer? _idle;
  bool _panelComposed = false;

  bool get _reduced => MediaQuery.disableAnimationsOf(context);

  @override
  void initState() {
    super.initState();
    _panelComposed = widget.panelOpen;
    _panel.animation.addStatusListener(_onPanelSettle);
    if (widget.focusOpen) _armIdle();
  }

  @override
  void didUpdateWidget(DesktopShellFrame oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.panelOpen != widget.panelOpen) {
      if (widget.panelOpen) _panelComposed = true;
      _drive(_panel, widget.panelOpen ? 1 : 0);
    }
    if (oldWidget.focusOpen != widget.focusOpen) {
      _drive(_focus, widget.focusOpen ? 1 : 0);
      if (widget.focusOpen) {
        _armIdle();
      } else {
        _idle?.cancel();
        _drive(_barAlpha, 1);
      }
    }
  }

  void _drive(SpringValue value, double target) => _reduced ? value.snapTo(target) : value.animateTo(target);

  double? _railTarget;

  /// The rail's width follows the window and Ctrl+B; asked for during layout, it moves after the frame
  /// (the first one lands at once).
  void _railTo(double target) {
    if (_railTarget == target) return;
    final first = _railTarget == null;
    _railTarget = target;
    if (first) {
      _rail.snapTo(target);
      return;
    }
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted && _railTarget == target) _drive(_rail, target);
    });
  }

  void _onPanelSettle(AnimationStatus status) {
    if (!widget.panelOpen && _panel.value <= 0.001 && _panelComposed && mounted) {
      setState(() => _panelComposed = false);
    }
  }

  /// Any pointer movement in Focus: the bar comes back, and leaves again after the idle time.
  void _onPointer() {
    if (!widget.focusOpen) return;
    _drive(_barAlpha, 1);
    _armIdle();
  }

  void _armIdle() {
    _idle?.cancel();
    _idle = Timer(const Duration(milliseconds: DesktopShellTokens.focusIdleMs), () {
      if (mounted && widget.focusOpen) _drive(_barAlpha, 0);
    });
  }

  @override
  void dispose() {
    _idle?.cancel();
    _panel.animation.removeStatusListener(_onPanelSettle);
    _panel.dispose();
    _rail.dispose();
    _focus.dispose();
    _barAlpha.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = DesktopShellColors.of(Theme.of(context).colorScheme);
    final padding = MediaQuery.viewPaddingOf(context);
    // With a caption strip the title row is drawn into it; otherwise below the status bar.
    final caption = widget.captionHeight;
    final statusTop = caption > 0 ? 0.0 : padding.top;
    final row = desktopTitleRow(caption, buttonsCentre: widget.captionButtonsCentre);
    final navigationBottom = padding.bottom;
    const roomRadius = BorderRadius.all(Radius.circular(DesktopShellTokens.roomCorner));
    return Listener(
      behavior: HitTestBehavior.translucent,
      onPointerHover: (_) => _onPointer(),
      onPointerMove: (_) => _onPointer(),
      onPointerDown: (_) => _onPointer(),
      // The window's own ground, and the Material every room's fields and ink sit on.
      child: Material(
        color: colors.window,
        child: LayoutBuilder(
          builder: (context, constraints) {
            final size = constraints.biggest;
            final railTarget = desktopRailWidth(size.width, expanded: widget.railExpanded, panelOpen: widget.panelOpen);
            _railTo(railTarget);
            final roomsTop = statusTop + row.roomsTop;
            final roomsBottom =
                size.height -
                navigationBottom -
                DesktopShellTokens.gap -
                DesktopShellTokens.barHeight -
                DesktopShellTokens.gap;
            final roomsHeight = math.max(0.0, roomsBottom - roomsTop);
            final restingStage = Size(
              desktopStageWidth(size.width, widget.panelOpen ? 1 : 0, railWidth: railTarget),
              roomsHeight,
            );
            return Stack(
              fit: StackFit.expand,
              children: [
                CustomMultiChildLayout(
                  delegate: _RoomsLayout(
                    panel: _panel.animation,
                    rail: _rail.animation,
                    rowTop: statusTop + row.top,
                    rowHeight: row.height,
                    roomsTop: roomsTop,
                    roomsHeight: roomsHeight,
                  ),
                  children: [
                    LayoutId(
                      id: _Slot.titleRow,
                      child: widget.titleRow(context, EdgeInsets.only(right: widget.captionEndInset)),
                    ),
                    LayoutId(
                      id: _Slot.rail,
                      child: ClipRRect(
                        borderRadius: roomRadius,
                        child: ColoredBox(
                          color: colors.room,
                          child: widget.rail(context, railTarget > DesktopShellTokens.railWidth),
                        ),
                      ),
                    ),
                    LayoutId(
                      id: _Slot.stage,
                      child: ClipRRect(
                        borderRadius: roomRadius,
                        child: DecoratedBox(
                          decoration: BoxDecoration(gradient: colors.stageGradient),
                          child: widget.stage(context, restingStage),
                        ),
                      ),
                    ),
                    if (_panelComposed)
                      LayoutId(
                        id: _Slot.panel,
                        child: ClipRRect(
                          borderRadius: roomRadius,
                          child: ColoredBox(color: colors.room, child: widget.panel),
                        ),
                      ),
                  ],
                ),
                // Full-window Focus over the rooms (fade + scale from 0.96 on the standard spring).
                AnimatedBuilder(
                  animation: _focus.animation,
                  builder: (context, child) {
                    final f = _focus.value.clamp(0.0, 1.0);
                    if (f <= 0.001 && !widget.focusOpen) return const SizedBox.shrink();
                    return IgnorePointer(
                      ignoring: !widget.focusOpen,
                      child: Opacity(
                        opacity: f,
                        child: Transform.scale(
                          scale: DesktopShellTokens.focusEnterScale + (1 - DesktopShellTokens.focusEnterScale) * f,
                          child: child,
                        ),
                      ),
                    );
                  },
                  child: widget.focus,
                ),
                Positioned(
                  left: DesktopShellTokens.gap,
                  right: DesktopShellTokens.gap,
                  bottom: navigationBottom + DesktopShellTokens.gap,
                  height: DesktopShellTokens.barHeight,
                  child: AnimatedBuilder(
                    animation: _barAlpha.animation,
                    builder: (context, child) {
                      final a = _barAlpha.value.clamp(0.0, 1.0);
                      // Faded out in Focus: the bar takes no clicks until the pointer moves again.
                      return IgnorePointer(
                        ignoring: a < 0.01,
                        child: Opacity(opacity: a, child: child),
                      );
                    },
                    child: ClipRRect(
                      borderRadius: roomRadius,
                      child: ColoredBox(
                        color: widget.focusOpen
                            ? colors.room.withValues(alpha: DesktopShellTokens.focusBarScrimAlpha)
                            : colors.room,
                        child: widget.bar,
                      ),
                    ),
                  ),
                ),
              ],
            );
          },
        ),
      ),
    );
  }
}

enum _Slot { titleRow, rail, stage, panel }

class _RoomsLayout extends MultiChildLayoutDelegate {
  _RoomsLayout({
    required this.panel,
    required this.rail,
    required this.rowTop,
    required this.rowHeight,
    required this.roomsTop,
    required this.roomsHeight,
  }) : super(relayout: Listenable.merge([panel, rail]));

  final Animation<double> panel;
  final Animation<double> rail;
  final double rowTop;
  final double rowHeight;
  final double roomsTop;
  final double roomsHeight;

  @override
  void performLayout(Size size) {
    const gap = DesktopShellTokens.gap;
    final panelWidth = desktopPanelWidth(size.width);
    final panelSpace = (panelWidth + gap) * panel.value.clamp(0.0, 1.0);
    final railWidth = rail.value;
    final stageStart = desktopStageStart(railWidth);
    final stageWidth = math.max(0.0, size.width - stageStart - gap - panelSpace);
    if (hasChild(_Slot.titleRow)) {
      layoutChild(_Slot.titleRow, BoxConstraints.tight(Size(size.width, rowHeight)));
      positionChild(_Slot.titleRow, Offset(0, rowTop));
    }
    layoutChild(_Slot.rail, BoxConstraints.tight(Size(railWidth, roomsHeight)));
    positionChild(_Slot.rail, Offset(gap, roomsTop));
    layoutChild(_Slot.stage, BoxConstraints.tight(Size(stageWidth, roomsHeight)));
    positionChild(_Slot.stage, Offset(stageStart, roomsTop));
    if (hasChild(_Slot.panel)) {
      layoutChild(_Slot.panel, BoxConstraints.tight(Size(panelWidth, roomsHeight)));
      positionChild(_Slot.panel, Offset(size.width - panelSpace, roomsTop));
    }
  }

  @override
  bool shouldRelayout(_RoomsLayout oldDelegate) =>
      oldDelegate.rowTop != rowTop ||
      oldDelegate.rowHeight != rowHeight ||
      oldDelegate.roomsTop != roomsTop ||
      oldDelegate.roomsHeight != roomsHeight ||
      oldDelegate.panel != panel ||
      oldDelegate.rail != rail;
}
