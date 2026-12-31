/// A piece of the Inbox pulled aside (Android ui/inbox/InboxSwipeState): toward the end it is archived, sliding off
/// from where it is; toward the start it goes into the Library ([InboxPullStart.keep]), or its songs are opened to be
/// checked first ([InboxPullStart.check]) while it springs home under them. A pill in the room it leaves says which.
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../theme/motion.dart';

/// What a pull toward the start does.
@immutable
final class InboxPullStart {
  /// Goes off that way; back home when [keep] answers false.
  const InboxPullStart.keep({required this.label, required Future<bool> Function() keep})
    : _keep = keep,
      _check = null,
      icon = YoinSymbols.libraryAdd;

  /// Opens something; the piece stays where it was.
  const InboxPullStart.check({required this.label, required VoidCallback check})
    : _check = check,
      _keep = null,
      icon = YoinSymbols.playlist;

  final String label;
  final IconData icon;
  final Future<bool> Function()? _keep;
  final VoidCallback? _check;
}

class InboxPull extends StatefulWidget {
  const InboxPull({
    super.key,
    required this.child,
    required this.archiveLabel,
    required this.onArchive,
    this.start,
    this.backdrop = true,
  });

  final Widget child;
  final String archiveLabel;

  /// Archives it; false: it is still listed, so it comes back. Asked for before the piece slides: it may be
  /// gone by the time it is off.
  final Future<bool> Function() Function() onArchive;
  final InboxPullStart? start;

  /// The ground behind it: a row covers its line; a print leans on the wall and shows only the pill.
  final bool backdrop;

  @override
  State<InboxPull> createState() => InboxPullState();
}

class InboxPullState extends State<InboxPull> with SingleTickerProviderStateMixin {
  late final SpringValue _dx = SpringValue(vsync: this, initial: 0, spring: YoinSprings.fastSpatial);
  double _width = 1;

  /// Sliding off to be archived: what archives it, until it is off.
  VoidCallback? _archive;
  bool _archiving = false;

  static const _threshold = 0.38;
  static const _flingVelocity = 900.0;

  /// Far enough off to archive it, before the spring has quite settled (Android FoldStartFraction).
  static const _offFraction = 0.97;

  @override
  void initState() {
    super.initState();
    _dx.animation.addListener(() {
      if (_archive != null && _dx.value.abs() >= _width * _offFraction) _commitArchive();
    });
  }

  @override
  void dispose() {
    // Left mid-slide: still archived, once the tree has settled.
    if (_archive case final archive?) scheduleMicrotask(archive);
    _dx.dispose();
    super.dispose();
  }

  bool get _rtl => Directionality.of(context) == TextDirection.rtl;

  /// 归档: it slides off toward the end from where it is, then leaves the list (Android InboxSwipeState.commit).
  void archive() {
    if (_archiving) return;
    _archiving = true;
    // Kept apart from the State: the piece may be gone by the time it is archived.
    final does = widget.onArchive();
    _archive = () => unawaited(
      does().then((gone) {
        // Still listed (the write failed): it comes back.
        if (gone || !mounted) return;
        _archiving = false;
        _dx.animateTo(0);
      }),
    );
    if (MediaQuery.maybeDisableAnimationsOf(context) ?? false) return _commitArchive();
    // Pulled all the way off already: the spring has nowhere to go.
    if (_dx.value.abs() >= _width * _offFraction) return _commitArchive();
    _dx.animateTo(_rtl ? -_width : _width);
  }

  void _commitArchive() {
    final archive = _archive;
    _archive = null;
    archive?.call();
  }

  void _start(InboxPullStart start) {
    if (start._check case final check?) {
      _dx.animateTo(0);
      check();
      return;
    }
    _dx.animateTo(_rtl ? _width : -_width);
    unawaited(
      start._keep!().then((ok) {
        if (!ok && mounted) _dx.animateTo(0);
      }),
    );
  }

  void _onUpdate(DragUpdateDetails d) {
    if (_archiving) return;
    final toStart = widget.start != null ? _width : _width * 0.12;
    _dx.snapTo((_dx.value + d.delta.dx).clamp(_rtl ? -_width : -toStart, _rtl ? toStart : _width));
  }

  void _onEnd(DragEndDetails d) {
    if (_archiving) return;
    final v = d.primaryVelocity ?? 0;
    // Toward the end (archive) is right in LTR, left in RTL; toward the start the other way.
    final towardEnd = _rtl ? -_dx.value : _dx.value;
    final velocityEnd = _rtl ? -v : v;
    final start = widget.start;
    if (towardEnd > _width * _threshold || velocityEnd > _flingVelocity) {
      archive();
    } else if (start != null && (towardEnd < -_width * _threshold || velocityEnd < -_flingVelocity)) {
      _start(start);
    } else {
      _dx.animateTo(0);
    }
  }

  @override
  Widget build(BuildContext context) {
    final start = widget.start;
    return LayoutBuilder(
      builder: (context, constraints) {
        _width = constraints.maxWidth;
        return Semantics(
          customSemanticsActions: {
            CustomSemanticsAction(label: widget.archiveLabel): archive,
            if (start != null) CustomSemanticsAction(label: start.label): () => _semanticStart(start),
          },
          child: GestureDetector(
            behavior: HitTestBehavior.translucent,
            onHorizontalDragUpdate: _onUpdate,
            onHorizontalDragEnd: _onEnd,
            onHorizontalDragCancel: () {
              if (!_archiving) _dx.animateTo(0);
            },
            child: AnimatedBuilder(
              animation: _dx.animation,
              builder: (context, child) {
                final dx = _dx.value;
                final toEnd = _rtl ? dx < 0 : dx > 0;
                return Stack(
                  clipBehavior: Clip.none,
                  children: [
                    if (dx != 0 && (toEnd || start != null))
                      Positioned.fill(
                        child: _PullPill(
                          archive: toEnd,
                          passed: dx.abs() > _width * _threshold,
                          label: toEnd ? widget.archiveLabel : start!.label,
                          icon: toEnd ? YoinSymbols.check : start!.icon,
                          ground: widget.backdrop,
                        ),
                      ),
                    Transform.translate(offset: Offset(dx, 0), child: child),
                  ],
                );
              },
              child: widget.child,
            ),
          ),
        );
      },
    );
  }

  /// Chosen from the actions of a screen reader: done where it stands.
  void _semanticStart(InboxPullStart start) => start._check != null ? start._check() : unawaited(start._keep!());
}

class _PullPill extends StatelessWidget {
  const _PullPill({
    required this.archive,
    required this.passed,
    required this.label,
    required this.icon,
    required this.ground,
  });

  final bool archive;
  final bool passed;
  final String label;
  final IconData icon;
  final bool ground;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final fill = passed ? (archive ? colors.primary : colors.tertiary) : colors.surfaceContainerHighest;
    final ink = passed ? (archive ? colors.onPrimary : colors.onTertiary) : colors.onSurfaceVariant;
    return ColoredBox(
      color: ground ? colors.surfaceContainerLow : colors.surface.withValues(alpha: 0),
      child: Align(
        alignment: archive ? AlignmentDirectional.centerStart : AlignmentDirectional.centerEnd,
        child: Padding(
          padding: EdgeInsets.symmetric(horizontal: ground ? 20 : 8),
          child: AnimatedContainer(
            duration: const Duration(milliseconds: 160),
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
            decoration: ShapeDecoration(color: fill, shape: const StadiumBorder()),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Icon(icon, size: 18, color: ink),
                const SizedBox(width: 6),
                Flexible(
                  child: Text(
                    label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: Theme.of(context).textTheme.labelLarge?.copyWith(color: ink),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
