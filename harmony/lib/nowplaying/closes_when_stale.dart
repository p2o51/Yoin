import 'package:flutter/widgets.dart';

/// Something opened for one song (the lyrics search, the LRC editor, a line's menu): once [listenable] tells and
/// [stale] says it speaks for a song that is gone, [close] sends it away, after the frame.
class ClosesWhenStale extends StatefulWidget {
  const ClosesWhenStale({
    super.key,
    required this.listenable,
    required this.stale,
    this.close = popRoute,
    required this.child,
  });

  final Listenable listenable;
  final bool Function() stale;

  /// With a context under what is to close; default: its route leaves as on back.
  final void Function(BuildContext context) close;
  final Widget child;

  static void popRoute(BuildContext context) {
    final route = ModalRoute.of(context);
    if (route == null || !route.isActive) return;
    final navigator = Navigator.of(context);
    route.isCurrent ? navigator.pop() : navigator.removeRoute(route);
  }

  @override
  State<ClosesWhenStale> createState() => _ClosesWhenStaleState();
}

class _ClosesWhenStaleState extends State<ClosesWhenStale> {
  bool _closed = false;

  @override
  void initState() {
    super.initState();
    widget.listenable.addListener(_check);
  }

  @override
  void didUpdateWidget(ClosesWhenStale old) {
    super.didUpdateWidget(old);
    if (old.listenable == widget.listenable) return;
    old.listenable.removeListener(_check);
    widget.listenable.addListener(_check);
  }

  @override
  void dispose() {
    widget.listenable.removeListener(_check);
    super.dispose();
  }

  void _check() {
    if (_closed || !widget.stale()) return;
    _closed = true;
    // The player may tell while it builds.
    WidgetsBinding.instance
      ..addPostFrameCallback((_) {
        if (mounted) widget.close(context);
      })
      ..ensureVisualUpdate();
  }

  @override
  Widget build(BuildContext context) => widget.child;
}
