/// The drop area's 粘贴 on HarmonyOS (YOI-97): the system Paste button
/// (PasteButton, drawn by the ArkTS Index page over Flutter) stands over this
/// slot, so a tap reads the pasteboard once without READ_PASTEBOARD: a
/// picture comes in as a shared one does, else the text opens the add sheet.
///
/// The platform's button floats over everything, so it stands only while the
/// slot is plainly on screen: its route on top and settled, its tab showing
/// at full strength (no page fading in or out), the slot still and wholly
/// inside the list, Now Playing closed.
/// Anything else takes it away, and the slot underneath (the pill's look)
/// does the plain 粘贴 (the add sheet) if it is tapped.
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../nowplaying/overlay_controller.dart' show NowPlayingOverlayScope;
import '../../platform/openin/open_in_host.dart';
import '../../theme/tokens.dart';

/// A drop-area pill's measures here: what the pill is laid out with, and what the platform's button is told.
InboxPasteLook inboxDropPillLook(BuildContext context) {
  final label = Theme.of(context).textTheme.labelLarge!;
  return InboxPasteLook(
    fontSize: MediaQuery.textScalerOf(context).scale(label.fontSize!),
    fontWeight: label.fontWeight!.value,
    iconSize: InboxDropTokens.pillIcon,
    gap: InboxDropTokens.pillGap,
    padding: InboxDropTokens.pillPadding,
  );
}

class InboxPasteSlot extends ConsumerStatefulWidget {
  const InboxPasteSlot({super.key, required this.child, required this.onPasted});

  /// The pill as it looks; under the platform's button, or alone without one.
  final Widget child;

  /// What the platform's button read.
  final ValueChanged<InboxPaste> onPasted;

  @override
  ConsumerState<InboxPasteSlot> createState() => _InboxPasteSlotState();
}

class _InboxPasteSlotState extends ConsumerState<InboxPasteSlot> with WidgetsBindingObserver {
  late final OpenInHost _host = ref.read(openInHostProvider);
  StreamSubscription<InboxPaste>? _pasted;
  ScrollPosition? _position;
  ModalRoute<Object?>? _route;
  Object? _playerController;
  Listenable? _player;
  (Rect, Color, Color, InboxPasteLook)? _placed;

  /// Where the slot was in the last frame.
  Rect? _last;
  bool _watching = false;

  @override
  void initState() {
    super.initState();
    if (!_host.supportsPaste) return;
    WidgetsBinding.instance.addObserver(this);
    _pasted = _host.inboxPasted.listen((paste) {
      // The one on top: the wall has a slot of its own under an opened picture's.
      if (mounted && (_route?.isCurrent ?? true)) widget.onPasted(paste);
    });
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (!_host.supportsPaste) return;
    final position = Scrollable.maybeOf(context)?.position;
    if (!identical(position, _position)) {
      _position?.removeListener(_onScroll);
      _position?.isScrollingNotifier.removeListener(_onScroll);
      _position = position?..addListener(_onScroll);
      position?.isScrollingNotifier.addListener(_onScroll);
    }
    final route = ModalRoute.of(context);
    if (!identical(route, _route)) {
      _route?.animation?.removeStatusListener(_onRouteMotion);
      _route?.secondaryAnimation?.removeStatusListener(_onRouteMotion);
      _route = route;
      route?.animation?.addStatusListener(_onRouteMotion);
      route?.secondaryAnimation?.addStatusListener(_onRouteMotion);
    }
    final player = NowPlayingOverlayScope.read(context);
    if (!identical(player, _playerController)) {
      _player?.removeListener(_onScroll);
      _playerController = player;
      // The controller (opened / closed) and its motion (sliding in or out).
      _player = player == null ? null : (Listenable.merge([player, player.motion])..addListener(_onScroll));
    }
  }

  void _onScroll() {
    if (_position?.isScrollingNotifier.value ?? false) {
      _hide();
    } else {
      _schedule();
    }
  }

  void _onRouteMotion(AnimationStatus _) => _schedule();

  @override
  void didChangeMetrics() => _schedule();

  /// Looks after every frame drawn while the Inbox is there (it asks for none itself): a page fading, a column
  /// opening beside it and the theme's change all move or colour the slot without a word to it.
  void _schedule() {
    if (_watching || !mounted) return;
    _watching = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _watching = false;
      if (!mounted) return;
      _place();
      if (TickerMode.valuesOf(context).enabled) _schedule();
    });
  }

  /// Whether a fade above the slot is under way.
  static bool _faded(RenderObject box) {
    for (RenderObject? node = box; node != null; node = node.parent) {
      final opacity = switch (node) {
        RenderOpacity(:final opacity) => opacity,
        RenderAnimatedOpacity(:final opacity) => opacity.value,
        _ => 1.0,
      };
      if (opacity < 0.995) return true;
    }
    return false;
  }

  bool get _plainlyShown {
    final route = _route;
    if (route != null) {
      if (!route.isCurrent) return false;
      if (route.animation != null && route.animation!.status != AnimationStatus.completed) return false;
      if (route.secondaryAnimation != null && route.secondaryAnimation!.status != AnimationStatus.dismissed) {
        return false;
      }
    }
    if (!TickerMode.valuesOf(context).enabled) return false;
    if (_position?.isScrollingNotifier.value ?? false) return false;
    final player = NowPlayingOverlayScope.read(context);
    if (player != null && player.isMounted) return false;
    return true;
  }

  void _place() {
    if (!mounted) return;
    final box = context.findRenderObject();
    if (!_plainlyShown || box is! RenderBox || !box.attached || !box.hasSize || _faded(box)) {
      _last = null;
      _hide();
      return;
    }
    final rect = box.localToGlobal(Offset.zero) & box.size;
    final last = _last;
    _last = rect;
    if (last == null || (last.topLeft - rect.topLeft).distance > 0.5 || (last.height - rect.height).abs() > 0.5) {
      // Just there or on its way: it stands once it is where it was a frame ago.
      if (last != null) _hide();
      WidgetsBinding.instance.scheduleFrame();
      return;
    }
    // Wholly inside the list (not under the chips above it or the bar below).
    final viewport = Scrollable.maybeOf(context)?.context.findRenderObject();
    if (viewport is RenderBox && viewport.attached && viewport.hasSize) {
      final shown = viewport.localToGlobal(Offset.zero) & viewport.size;
      if (shown.intersect(rect) != rect) {
        _hide();
        return;
      }
    }
    final scheme = Theme.of(context).colorScheme;
    final look = inboxDropPillLook(context);
    final placed = (rect, scheme.primary, scheme.onPrimary, look);
    if (placed == _placed) return;
    _placed = placed;
    unawaited(_host.showInboxPaste(rect, background: scheme.primary, foreground: scheme.onPrimary, look: look));
  }

  void _hide() {
    if (_placed == null) return;
    _placed = null;
    unawaited(_host.hideInboxPaste());
  }

  @override
  void dispose() {
    if (_host.supportsPaste) {
      WidgetsBinding.instance.removeObserver(this);
      _position?.removeListener(_onScroll);
      _position?.isScrollingNotifier.removeListener(_onScroll);
      _route?.animation?.removeStatusListener(_onRouteMotion);
      _route?.secondaryAnimation?.removeStatusListener(_onRouteMotion);
      _player?.removeListener(_onScroll);
      unawaited(_pasted?.cancel());
      _hide();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    if (!_host.supportsPaste) return widget.child;
    // Depend on what moves it: the route's state, the tab's ticker mode.
    ModalRoute.of(context);
    TickerMode.valuesOf(context);
    _schedule();
    // The platform's button carries its own name; this is only where it stands while it does.
    return widget.child;
  }
}
