import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/foundation.dart' show ValueListenable;
import 'package:flutter/material.dart';

import '../theme/motion.dart';
import '../theme/tokens.dart';
import 'desktop_layout.dart';
import 'desktop_strings.dart';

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
/// the window has one), the Library panel, the gutter, the stage, the optional Now Playing panel and the
/// playback bar, with full-window Focus over the rooms. It only places things; every slot is the app's own
/// content.
///
/// The Library panel (YOI-93, the Mac's LibraryAndPage) is always there: collapsed it is the rail of covers
/// ([rail]), open it is [libraryPanel] at the user's width ([desktopLibraryLayout]). The gutter beside it drags
/// that width ([onLibraryDrag] while it moves, [onLibraryDragEnd] when let go: under [desktopLibrarySnap] the
/// rail), and a double-click on it folds or unfolds ([onLibraryToggle]). Folding and unfolding glide on the
/// spatial spring; a drag and a window resize follow at once. [libraryFullScreen]: the Library fills the
/// content area — its room and the gutter give way to the stage, which shows the Library page.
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
    required this.libraryOpen,
    required this.titleRow,
    required this.rail,
    required this.libraryPanel,
    required this.stage,
    required this.panel,
    required this.focus,
    required this.bar,
    this.focusHeld,
    this.captionHeight = 0,
    this.captionButtonsCentre,
    this.captionEndInset = 0,
    this.libraryWidth = DesktopShellTokens.libraryDefaultWidth,
    this.libraryDragWidth,
    this.libraryFullScreen = false,
    this.onLibraryDrag,
    this.onLibraryDragEnd,
    this.onLibraryToggle,
  });

  final bool panelOpen;
  final bool focusOpen;

  /// The Library panel open (names, chips, its search) as the user left it; the window may still fold it.
  final bool libraryOpen;

  /// The open panel's width as last dragged.
  final double libraryWidth;

  /// The width the gutter is being dragged to (already the rail or within the open range); null: no drag.
  final double? libraryDragWidth;

  /// The Library fills the content area: its room and the gutter glide away, and back when a page opens over it.
  final bool libraryFullScreen;

  final ValueChanged<double>? onLibraryDrag;
  final VoidCallback? onLibraryDragEnd;
  final VoidCallback? onLibraryToggle;

  /// The title row, given the room the window's caption buttons leave it.
  final Widget Function(BuildContext context, EdgeInsets captionInsets) titleRow;
  final Widget rail;
  final Widget libraryPanel;
  final Widget Function(BuildContext context, Size restingSize) stage;
  final Widget panel;

  /// Full-window Focus, given how far in it is (0 to 1): it brings itself in and out ([DesktopFocus.enter]);
  /// and the bar's fade, which its own keys share.
  final Widget Function(BuildContext context, Animation<double> enter, Animation<double> bar) focus;
  final Widget bar;

  /// Focus is still on its way out by its own clock: it stays in sight.
  final ValueListenable<bool>? focusHeld;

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

  /// The Library's width while it folds or unfolds ([_gliding]); otherwise the width is laid out as asked.
  late final SpringValue _library = SpringValue(
    vsync: this,
    initial: DesktopShellTokens.railWidth,
    spring: YoinSprings.standardDefaultSpatial,
  );
  bool _gliding = false;

  /// 0 → 1: the Library filling the content area.
  late final SpringValue _full = SpringValue(
    vsync: this,
    initial: widget.libraryFullScreen ? 1 : 0,
    spring: YoinSprings.standardDefaultSpatial,
  );

  /// The window's width and the Library as last laid out (a fold starts from there; a drag from its width).
  double? _windowWidth;
  DesktopLibraryLayout? _libraryLayout;
  double _libraryShown = DesktopShellTokens.railWidth;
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
    _library.animation.addStatusListener(_onLibrarySettle);
    if (widget.focusOpen) _armIdle();
  }

  DesktopLibraryLayout _libraryFor(double windowWidth, DesktopShellFrame frame) => desktopLibraryLayout(
    windowWidth,
    open: frame.libraryOpen,
    panelOpen: frame.panelOpen,
    wantedWidth: frame.libraryWidth,
  );

  void _onLibrarySettle(AnimationStatus status) {
    if (status == AnimationStatus.completed && _gliding && mounted) setState(() => _gliding = false);
  }

  @override
  void didUpdateWidget(DesktopShellFrame oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.panelOpen != widget.panelOpen) {
      if (widget.panelOpen) _panelComposed = true;
      _drive(_panel, widget.panelOpen ? 1 : 0);
    }
    // The Library folds or unfolds (its key, Ctrl+B, a double-click, the window or the panel): it glides
    // from where it is. A drag follows the pointer and a resize the window, both at once.
    final window = _windowWidth;
    if (window != null && oldWidget.libraryDragWidth == null && widget.libraryDragWidth == null) {
      final before = _libraryFor(window, oldWidget);
      final after = _libraryFor(window, widget);
      if (before.open != after.open) {
        if (_reduced) {
          _gliding = false;
        } else {
          _library.snapTo(_gliding ? _library.value : _libraryShown);
          _gliding = true;
          _library.animateTo(after.width);
        }
      }
    }
    if (oldWidget.libraryDragWidth == null && widget.libraryDragWidth != null) _gliding = false;
    if (oldWidget.libraryFullScreen != widget.libraryFullScreen) {
      _drive(_full, widget.libraryFullScreen ? 1 : 0);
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
    _library.animation.removeStatusListener(_onLibrarySettle);
    _panel.dispose();
    _library.dispose();
    _full.dispose();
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
            final layout = _libraryFor(size.width, widget);
            _windowWidth = size.width;
            _libraryLayout = layout;
            final libraryTarget = widget.libraryDragWidth ?? layout.width;
            if (!_gliding) _libraryShown = libraryTarget;
            final roomsTop = statusTop + row.roomsTop;
            final roomsBottom =
                size.height -
                navigationBottom -
                DesktopShellTokens.gap -
                DesktopShellTokens.barHeight -
                DesktopShellTokens.gap;
            final roomsHeight = math.max(0.0, roomsBottom - roomsTop);
            final restingStage = Size(
              desktopStageWidth(
                size.width,
                widget.panelOpen ? 1 : 0,
                railWidth: libraryTarget,
                fullScreen: widget.libraryFullScreen ? 1 : 0,
              ),
              roomsHeight,
            );
            return Stack(
              fit: StackFit.expand,
              children: [
                CustomMultiChildLayout(
                  delegate: _RoomsLayout(
                    panel: _panel.animation,
                    library: _library.animation,
                    libraryFixed: _gliding ? null : libraryTarget,
                    full: _full.animation,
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
                      id: _Slot.library,
                      child: ClipRRect(
                        key: const ValueKey('desktop-library-room'),
                        borderRadius: roomRadius,
                        child: ColoredBox(
                          color: colors.room,
                          child: _LibraryRoom(full: _full.animation, rail: widget.rail, panel: widget.libraryPanel),
                        ),
                      ),
                    ),
                    LayoutId(
                      id: _Slot.gutter,
                      child: _Gutter(
                        full: _full.animation,
                        onDragStart: () => _gliding ? _library.value : _libraryShown,
                        onDrag: (raw) => widget.onLibraryDrag?.call(
                          desktopLibraryDragWidth(raw, _libraryLayout?.maxWidth ?? layout.maxWidth),
                        ),
                        onDragEnd: () => widget.onLibraryDragEnd?.call(),
                        onDoubleTap: () => widget.onLibraryToggle?.call(),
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
                // Full-window Focus over the rooms, on the standard spring. Closed it is out of sight, but there: what its
                // next opening needs is at hand.
                AnimatedBuilder(
                  animation: Listenable.merge([_focus.animation, widget.focusHeld]),
                  builder: (context, child) {
                    final f = _focus.value.clamp(0.0, 1.0);
                    final gone = f <= 0.001 && !widget.focusOpen && !(widget.focusHeld?.value ?? false);
                    return Offstage(
                      offstage: gone,
                      child: ExcludeFocus(
                        excluding: !widget.focusOpen,
                        child: IgnorePointer(ignoring: !widget.focusOpen, child: child),
                      ),
                    );
                  },
                  child: widget.focus(context, _focus.animation, _barAlpha.animation),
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
                      child: AnimatedBuilder(
                        animation: _focus.animation,
                        builder: (context, child) => ColoredBox(
                          color: colors.room.withValues(
                            alpha: 1 - (1 - DesktopShellTokens.focusBarScrimAlpha) * _focus.value.clamp(0.0, 1.0),
                          ),
                          child: child,
                        ),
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

enum _Slot { titleRow, library, gutter, stage, panel }

class _RoomsLayout extends MultiChildLayoutDelegate {
  _RoomsLayout({
    required this.panel,
    required this.library,
    required this.libraryFixed,
    required this.full,
    required this.rowTop,
    required this.rowHeight,
    required this.roomsTop,
    required this.roomsHeight,
  }) : super(relayout: Listenable.merge([panel, library, full]));

  final Animation<double> panel;

  /// The Library's width while it glides; [libraryFixed] otherwise.
  final Animation<double> library;
  final double? libraryFixed;
  final Animation<double> full;
  final double rowTop;
  final double rowHeight;
  final double roomsTop;
  final double roomsHeight;

  @override
  void performLayout(Size size) {
    const gap = DesktopShellTokens.gap;
    final panelWidth = desktopPanelWidth(size.width);
    final panelSpace = (panelWidth + gap) * panel.value.clamp(0.0, 1.0);
    final libraryWidth = libraryFixed ?? library.value;
    final f = full.value.clamp(0.0, 1.0);
    final stageStart = desktopStageStart(libraryWidth, f);
    final stageWidth = math.max(0.0, size.width - stageStart - gap - panelSpace);
    if (hasChild(_Slot.titleRow)) {
      layoutChild(_Slot.titleRow, BoxConstraints.tight(Size(size.width, rowHeight)));
      positionChild(_Slot.titleRow, Offset(0, rowTop));
    }
    final room = libraryWidth * (1 - f);
    layoutChild(_Slot.library, BoxConstraints.tight(Size(room, roomsHeight)));
    positionChild(_Slot.library, Offset(gap, roomsTop));
    layoutChild(_Slot.gutter, BoxConstraints.tight(Size(gap * (1 - f), roomsHeight)));
    positionChild(_Slot.gutter, Offset(gap + room, roomsTop));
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
      oldDelegate.library != library ||
      oldDelegate.libraryFixed != libraryFixed ||
      oldDelegate.full != full;
}

/// The outgoing side's contents while the Library goes full screen or comes back: gone by 30 % of the way.
double _fadeOut(double p) => (1 - p / 0.3).clamp(0.0, 1.0);

/// The Library room's contents at its width: the rail of covers and the open panel cross-fade as its edge
/// moves, each laid out at its own width (the rail's, or at least the panel's least) and uncovered by the edge.
class _LibraryRoom extends StatelessWidget {
  const _LibraryRoom({required this.full, required this.rail, required this.panel});

  final Animation<double> full;
  final Widget rail;
  final Widget panel;

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: full,
      builder: (context, _) => LayoutBuilder(
        builder: (context, constraints) {
          final f = full.value.clamp(0.0, 1.0);
          final fade = _fadeOut(f);
          // The room narrows as the Library fills the content area: read its own width from before.
          final width = f > 0 && f < 1 ? constraints.maxWidth / (1 - f) : constraints.maxWidth;
          const rail0 = DesktopShellTokens.railWidth;
          final railAlpha = (1 - (width - rail0) / DesktopShellTokens.railFadeSpan).clamp(0.0, 1.0) * fade;
          final panelAlpha =
              ((width - DesktopShellTokens.panelFadeFrom) / DesktopShellTokens.panelFadeSpan).clamp(0.0, 1.0) * fade;
          Widget at(double w, double alpha, Widget child) => IgnorePointer(
            ignoring: alpha < 0.5,
            child: ExcludeFocus(
              excluding: alpha < 0.5,
              child: Opacity(
                opacity: alpha,
                child: OverflowBox(alignment: AlignmentDirectional.centerStart, minWidth: w, maxWidth: w, child: child),
              ),
            ),
          );
          return Stack(
            fit: StackFit.expand,
            children: [
              if (railAlpha > 0) at(rail0, railAlpha, rail),
              if (panelAlpha > 0) at(math.max(width, DesktopShellTokens.libraryMinOpen), panelAlpha, panel),
            ],
          );
        },
      ),
    );
  }
}

/// The gutter between the Library and the page (the Mac's Gutter): the resize cursor; a hairline while hovered
/// (outline) or dragged (primary). A drag sizes the Library from its width when the drag began; a
/// double-click folds or unfolds it.
class _Gutter extends StatefulWidget {
  const _Gutter({
    required this.full,
    required this.onDragStart,
    required this.onDrag,
    required this.onDragEnd,
    required this.onDoubleTap,
  });

  final Animation<double> full;

  /// The Library's width when the drag begins.
  final ValueGetter<double> onDragStart;

  /// The raw width the pointer asks for.
  final ValueChanged<double> onDrag;
  final VoidCallback onDragEnd;
  final VoidCallback onDoubleTap;

  @override
  State<_Gutter> createState() => _GutterState();
}

class _GutterState extends State<_Gutter> {
  bool _hovered = false;
  bool _dragging = false;
  double _raw = 0;

  void _end() {
    if (!_dragging) return;
    setState(() => _dragging = false);
    widget.onDragEnd();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final line = _dragging
        ? colors.primary
        : _hovered
        ? colors.outline
        : Colors.transparent;
    return AnimatedBuilder(
      animation: widget.full,
      builder: (context, child) => IgnorePointer(ignoring: widget.full.value > 0.5, child: child),
      child: Semantics(
        label: DesktopStrings.of(context).libraryResize,
        child: MouseRegion(
          key: const ValueKey('desktop-library-gutter'),
          cursor: SystemMouseCursors.resizeColumn,
          onEnter: (_) => setState(() => _hovered = true),
          onExit: (_) => setState(() => _hovered = false),
          child: GestureDetector(
            behavior: HitTestBehavior.opaque,
            onHorizontalDragStart: (_) {
              _raw = widget.onDragStart();
              setState(() => _dragging = true);
            },
            onHorizontalDragUpdate: (details) {
              _raw += details.delta.dx;
              widget.onDrag(_raw);
            },
            onHorizontalDragEnd: (_) => _end(),
            onHorizontalDragCancel: _end,
            onDoubleTap: widget.onDoubleTap,
            child: Center(
              child: Padding(
                padding: const EdgeInsets.symmetric(vertical: DesktopShellTokens.gutterLineInset),
                child: Container(
                  width: DesktopShellTokens.gutterLine,
                  decoration: BoxDecoration(
                    color: line,
                    borderRadius: BorderRadius.circular(DesktopShellTokens.gutterLine / 2),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}
