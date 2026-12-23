import 'package:flutter/widgets.dart';

import '../../detail/playlist_row_presence.dart' show PresenceRow;
import '../../theme/motion.dart';

/// One child of a lanes layout from [LanePresenceBook.layOut]. A [leaving] one keeps the place it had, takes no
/// room and is painted under the rest while it fades: the layout must leave its offset alone.
@immutable
final class LanePiece {
  const LanePiece(this.key, this.rowKey, this.child, {required this.leaving});
  final Key key;

  /// The [PresenceRow]'s own key.
  final Key rowKey;
  final Widget child;
  final bool leaving;
}

/// Pieces of a masonry coming and going (RowPresenceBook's counterpart for lanes, where a height folding away
/// would send the pieces under it from lane to lane): the lanes close up at once, the pieces that stay travel
/// there (SpringPlacement), one that left fades where it was and a new one fades in. The first ones are simply there.
///
/// Held by the State; [layOut] runs in build. [onChanged] asks for a build once one has gone.
final class LanePresenceBook {
  LanePresenceBook({required this.onChanged, this.freshOnReturn = false});

  final VoidCallback onChanged;

  /// A piece that comes back while it still fades is built anew (one swiped off must not come back swiped off).
  final bool freshOnReturn;

  Map<Key, PresenceRow> _shown = const {};
  final _leaving = <Key, PresenceRow>{};
  final _builds = <Key, int>{};
  bool _first = true;

  /// The lanes' children for [rows], those on their way out first (under the rest).
  List<LanePiece> layOut(List<PresenceRow> rows) {
    final current = {for (final r in rows) r.key: r};
    for (final MapEntry(:key, :value) in _shown.entries) {
      if (!current.containsKey(key)) _leaving[key] = value;
    }
    for (final key in current.keys) {
      if (_leaving.remove(key) != null && freshOnReturn) _builds[key] = (_builds[key] ?? 0) + 1;
    }
    _shown = current;
    // Read once, as a piece first builds.
    final appear = !_first;
    _first = false;
    LanePiece piece(PresenceRow r, {required bool leaving}) {
      final key = ValueKey((r.key, _builds[r.key] ?? 0));
      return LanePiece(
        key,
        r.key,
        _LanePresence(
          present: !leaving,
          appear: appear,
          onGone: () {
            if (_leaving.remove(r.key) != null) onChanged();
          },
          child: r.child,
        ),
        leaving: leaving,
      );
    }

    return [for (final r in _leaving.values) piece(r, leaving: true), for (final r in rows) piece(r, leaving: false)];
  }
}

class _LanePresence extends StatefulWidget {
  const _LanePresence({required this.present, required this.appear, required this.onGone, required this.child});

  final bool present;
  final bool appear;
  final VoidCallback onGone;
  final Widget child;

  @override
  State<_LanePresence> createState() => _LanePresenceState();
}

class _LanePresenceState extends State<_LanePresence> with SingleTickerProviderStateMixin {
  late final SpringValue _alpha = SpringValue(
    vsync: this,
    initial: widget.appear ? 0 : 1,
    spring: YoinSprings.defaultEffects,
  );

  @override
  void initState() {
    super.initState();
    _alpha.animation.addStatusListener((status) {
      if (status == AnimationStatus.completed && !widget.present && mounted) widget.onGone();
    });
    _alpha.animateTo(1);
  }

  @override
  void didUpdateWidget(_LanePresence old) {
    super.didUpdateWidget(old);
    if (old.present == widget.present) return;
    if (MediaQuery.maybeDisableAnimationsOf(context) ?? false) {
      _alpha.snapTo(widget.present ? 1 : 0);
      // The pieces around it are in place at once: so is its going.
      if (!widget.present) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (mounted && !widget.present) widget.onGone();
        });
      }
    } else {
      _alpha.animateTo(widget.present ? 1 : 0);
    }
  }

  @override
  void dispose() {
    _alpha.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => IgnorePointer(
    ignoring: !widget.present,
    child: ExcludeSemantics(
      excluding: !widget.present,
      child: FadeTransition(opacity: _alpha.animation, child: widget.child),
    ),
  );
}
