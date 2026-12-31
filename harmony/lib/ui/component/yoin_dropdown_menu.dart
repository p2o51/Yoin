import 'dart:math' as math;

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../theme/motion.dart';

/// One row of a [showYoinDropdownMenu].
@immutable
final class YoinMenuItem<T> {
  const YoinMenuItem({
    required this.value,
    required this.label,
    this.icon,
    this.leading,
    this.checked = false,
    this.trailingText,
    this.trailingAccent = false,
    this.heading,
    this.enabled = true,
  });

  final T value;
  final String label;
  final IconData? icon;

  /// In place of [icon]: a glyph that isn't a symbol (a service's mark).
  final Widget? leading;

  /// [trailingText] in the primary colour (the Open in Yoin account menu's "Open").
  final bool trailingAccent;

  /// A section label over this row (the Open in Yoin account menu's "Other
  /// accounts"), set off from the rows above by a divider.
  final String? heading;

  /// A value quieter at the item's end (a note's realign shows the moment it
  /// would move to), set apart by space, not a dot.
  final String? trailingText;

  /// False for a row that only says something: dimmed, and a tap does nothing.
  final bool enabled;

  /// Shows a trailing check (the active choice).
  final bool checked;
}

/// Yoin's dropdown menu (component/YoinDropdownMenu.kt): an M3 Expressive
/// menu surface opening from [anchor] (global rect) — below it, or above
/// when there is no room — scaling from its top edge and fading in on a
/// spring; tapping outside or system back closes it (Navigator.pop).
/// Resolves with the chosen value, or null. [live]: the rows from here on, for
/// a menu whose rows can change while it is open.
Future<T?> showYoinDropdownMenu<T>({
  required BuildContext context,
  required Rect anchor,
  required List<YoinMenuItem<T>> items,
  String? semanticLabel,
  ValueListenable<List<YoinMenuItem<T>>>? live,
}) => Navigator.of(context).push(
  _MenuRoute<T>(
    anchor: anchor,
    items: items,
    live: live,
    semanticLabel: semanticLabel,
    capturedThemes: InheritedTheme.capture(from: context, to: Navigator.of(context).context),
  ),
);

/// The global rect of the widget [context] belongs to.
Rect globalRectOf(BuildContext context) {
  final box = context.findRenderObject()! as RenderBox;
  return box.localToGlobal(Offset.zero) & box.size;
}

class _MenuRoute<T> extends PopupRoute<T> {
  _MenuRoute({required this.anchor, required this.items, required this.capturedThemes, this.semanticLabel, this.live});

  final Rect anchor;
  final List<YoinMenuItem<T>> items;
  final ValueListenable<List<YoinMenuItem<T>>>? live;
  final CapturedThemes capturedThemes;
  final String? semanticLabel;

  @override
  Color? get barrierColor => null;
  @override
  bool get barrierDismissible => true;
  @override
  String? get barrierLabel => semanticLabel ?? 'Dismiss';
  @override
  Duration get transitionDuration => const Duration(milliseconds: 300);

  @override
  Simulation? createSimulation({required bool forward}) => SpringSimulation(
    YoinSprings.standardDefaultSpatial,
    controller?.value ?? (forward ? 0 : 1),
    forward ? 1 : 0,
    controller?.velocity ?? 0,
    tolerance: const Tolerance(distance: 0.001, velocity: 0.01),
  );

  @override
  Widget buildPage(BuildContext context, Animation<double> animation, Animation<double> secondaryAnimation) {
    final media = MediaQuery.of(context);
    return capturedThemes.wrap(
      CustomSingleChildLayout(
        delegate: _MenuLayout(_local(anchor), media.padding),
        child: AnimatedBuilder(
          animation: animation,
          builder: (context, child) {
            final t = animation.value;
            return Opacity(
              opacity: (t * 1.6).clamp(0.0, 1.0),
              child: Transform.scale(
                alignment: Alignment.topCenter,
                scaleY: 0.6 + 0.4 * t.clamp(0.0, 1.2),
                scaleX: 0.9 + 0.1 * t.clamp(0.0, 1.0),
                child: child,
              ),
            );
          },
          child: switch (live) {
            null => _MenuSurface<T>(items: items),
            final live => ValueListenableBuilder(
              valueListenable: live,
              builder: (_, items, _) => _MenuSurface<T>(items: items),
            ),
          },
        ),
      ),
    );
  }
}

extension on _MenuRoute<Object?> {
  /// [anchor] in the navigator's own coordinates: the window's on the app's navigator; a navigator drawn
  /// scaled (the Tips demo phone's) opens the menu where the anchor is drawn on it.
  Rect _local(Rect anchor) {
    final box = navigator?.overlay?.context.findRenderObject();
    if (box is! RenderBox || !box.attached || !box.hasSize) return anchor;
    return Rect.fromPoints(box.globalToLocal(anchor.topLeft), box.globalToLocal(anchor.bottomRight));
  }
}

class _MenuLayout extends SingleChildLayoutDelegate {
  _MenuLayout(this.anchor, this.padding);

  final Rect anchor;
  final EdgeInsets padding;

  @override
  BoxConstraints getConstraintsForChild(BoxConstraints constraints) => BoxConstraints(
    minWidth: 112,
    maxWidth: math.min(280, constraints.maxWidth - 32),
    maxHeight: constraints.maxHeight - padding.vertical - 32,
  );

  @override
  Offset getPositionForChild(Size size, Size childSize) {
    final double left = anchor.left.clamp(16.0, math.max(16.0, size.width - childSize.width - 16));
    final below = anchor.bottom + 4;
    final double top = below + childSize.height <= size.height - padding.bottom - 16
        ? below
        : math.max(padding.top + 16, anchor.top - 4 - childSize.height);
    return Offset(left, top);
  }

  @override
  bool shouldRelayout(_MenuLayout old) => old.anchor != anchor || old.padding != padding;
}

class _MenuSurface<T> extends StatelessWidget {
  const _MenuSurface({required this.items});

  final List<YoinMenuItem<T>> items;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    return Material(
      color: colors.surfaceContainer,
      elevation: 3,
      shadowColor: colors.shadow,
      shape: RoundedSuperellipseBorder(borderRadius: BorderRadius.circular(16)),
      clipBehavior: Clip.antiAlias,
      child: SingleChildScrollView(
        padding: const EdgeInsets.symmetric(vertical: 8),
        child: IntrinsicWidth(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              for (final (i, item) in items.indexed) ...[
                if (item.heading != null) ...[
                  if (i > 0) Divider(height: 17, thickness: 1, color: colors.outlineVariant),
                  Semantics(
                    header: true,
                    child: Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 6),
                      child: Text(item.heading!, style: text.labelMedium?.copyWith(color: colors.onSurfaceVariant)),
                    ),
                  ),
                ],
                InkWell(
                  onTap: item.enabled ? () => Navigator.of(context).pop(item.value) : null,
                  child: Semantics(
                    selected: item.checked,
                    enabled: item.enabled ? null : false,
                    child: Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 14),
                      child: Row(
                        children: [
                          if (item.leading != null) ...[
                            IconTheme.merge(
                              data: IconThemeData(size: 22, color: colors.onSurfaceVariant),
                              child: item.leading!,
                            ),
                            const SizedBox(width: 12),
                          ] else if (item.icon != null) ...[
                            Icon(
                              item.icon,
                              size: 22,
                              color: item.enabled ? colors.onSurfaceVariant : colors.onSurface.withValues(alpha: 0.38),
                            ),
                            const SizedBox(width: 12),
                          ],
                          Expanded(
                            child: Text(
                              item.label,
                              style: text.titleMedium?.copyWith(
                                color: item.enabled ? colors.onSurface : colors.onSurface.withValues(alpha: 0.38),
                              ),
                            ),
                          ),
                          if (item.trailingText != null) ...[
                            const SizedBox(width: 12),
                            Text(
                              item.trailingText!,
                              style: text.labelLarge?.copyWith(
                                color: item.trailingAccent ? colors.primary : colors.onSurfaceVariant,
                                fontFeatures: const [FontFeature.tabularFigures()],
                              ),
                            ),
                          ],
                          if (item.checked) ...[
                            const SizedBox(width: 12),
                            Icon(YoinSymbols.check, size: 22, color: colors.primary),
                          ],
                        ],
                      ),
                    ),
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}
