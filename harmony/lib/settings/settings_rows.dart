import 'package:flutter/material.dart';

import '../detail/playlist_row_presence.dart';
import '../home/widgets/seam.dart' show SeamFade;
import '../theme/motion.dart';
import '../ui/component/seam/seam_dissolve.dart';
import 'settings_colors.dart';
import 'settings_components.dart';
import 'settings_metrics.dart';

// Settings rows (SettingsComponents.kt SettingsSegments / SettingsItem /
// SettingsRowIcon, SettingsScreen.kt SelectableSegment): each row its own
// segment on the row surface, a plain line icon, title and summary.

/// The open row in the two-pane list takes the detail pane's colour
/// (SettingsSurfaces.rowSelected); the list pane steps down to surfaceDim.
Color settingsRowSelectedColor(ColorScheme scheme) => scheme.surfaceContainer;
Color settingsListPaneColor(ColorScheme scheme) => scheme.surfaceDim;

/// A group's rows without the label: each one a segment shaped by its place
/// in the stack ([settingsSegmentShape]), 2 apart. A row whose index is in
/// [selected] is the open one (list-detail): it takes the pane's colour on
/// the effects spring and rounds all its corners on the spatial spring. With
/// [rowsComeAndGo], a row that leaves folds away and a new one opens in its
/// place (the Downloads list); its rows need keys.
class SettingsSegments extends StatelessWidget {
  const SettingsSegments({
    super.key,
    required this.children,
    this.selected = const {},
    this.rowsComeAndGo = false,
  });

  final List<Widget> children;
  final Set<int> selected;
  final bool rowsComeAndGo;

  @override
  Widget build(BuildContext context) {
    if (rowsComeAndGo) return _LivingSegments(selected: selected, children: children);
    final count = children.length;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (var i = 0; i < count; i++) ...[
          if (i > 0) const SizedBox(height: SettingsMetrics.segmentGap),
          _Segment(index: i, count: count, selected: selected.contains(i), child: children[i]),
        ],
      ],
    );
  }
}

/// [SettingsSegments] whose rows come and go ([RowPresenceBook]).
class _LivingSegments extends StatefulWidget {
  const _LivingSegments({required this.children, required this.selected});

  final List<Widget> children;
  final Set<int> selected;

  @override
  State<_LivingSegments> createState() => _LivingSegmentsState();
}

class _LivingSegmentsState extends State<_LivingSegments> {
  late final RowPresenceBook _presence = RowPresenceBook(
    onChanged: () {
      if (mounted) setState(() {});
    },
  );

  @override
  Widget build(BuildContext context) {
    final children = widget.children;
    final count = children.length;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: _presence.layOut([
        for (var i = 0; i < count; i++)
          PresenceRow(
            ValueKey<Object>(children[i].key ?? i),
            _Segment(
              index: i,
              count: count,
              selected: widget.selected.contains(i),
              reshapes: true,
              child: children[i],
            ),
          ),
      ]),
    );
  }
}

/// A labelled group: the primary label, then its rows.
class SettingsGroup extends StatelessWidget {
  const SettingsGroup({
    super.key,
    required this.title,
    required this.children,
    this.selected = const {},
    this.rowsComeAndGo = false,
  });

  final String title;
  final List<Widget> children;
  final Set<int> selected;

  /// See [SettingsSegments.rowsComeAndGo].
  final bool rowsComeAndGo;

  @override
  Widget build(BuildContext context) => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SettingsGroupLabel(title: title),
          const SizedBox(height: SettingsMetrics.groupLabelGap),
          SettingsSegments(selected: selected, rowsComeAndGo: rowsComeAndGo, children: children),
        ],
      );
}

class _Segment extends StatefulWidget {
  const _Segment({
    required this.index,
    required this.count,
    required this.selected,
    this.reshapes = false,
    required this.child,
  });

  final int index;
  final int count;
  final bool selected;

  /// In a group whose rows come and go: it draws the gap over it, and takes a
  /// new place's gap and corners on the spatial spring.
  final bool reshapes;
  final Widget child;

  @override
  State<_Segment> createState() => _SegmentState();
}

class _SegmentState extends State<_Segment> with TickerProviderStateMixin {
  late final SpringValue _colour = SpringValue(
    vsync: this,
    initial: widget.selected ? 1 : 0,
    spring: SettingsSprings.effects,
  );
  late final SpringValue _corners = SpringValue(
    vsync: this,
    initial: widget.selected ? 1 : 0,
    spring: SettingsSprings.spatial,
  );

  /// How rounded its top and bottom are for its place: 0 inside the group, 1 at its edge.
  late final SpringValue _top = SpringValue(vsync: this, initial: _topEdge, spring: SettingsSprings.spatial);
  late final SpringValue _bottom = SpringValue(vsync: this, initial: _bottomEdge, spring: SettingsSprings.spatial);

  double get _topEdge => widget.index == 0 ? 1 : 0;
  double get _bottomEdge => widget.index == widget.count - 1 ? 1 : 0;

  @override
  void initState() {
    super.initState();
    // Eagerly: a lazy field first read in dispose() would build a ticker on a dead element.
    if (widget.reshapes) {
      _top;
      _bottom;
    }
  }

  @override
  void didUpdateWidget(_Segment old) {
    super.didUpdateWidget(old);
    final reduce = MediaQuery.maybeDisableAnimationsOf(context) ?? false;
    if (widget.reshapes) {
      reduce ? _top.snapTo(_topEdge) : _top.animateTo(_topEdge);
      reduce ? _bottom.snapTo(_bottomEdge) : _bottom.animateTo(_bottomEdge);
    }
    if (old.selected == widget.selected) return;
    final target = widget.selected ? 1.0 : 0.0;
    if (reduce) {
      _colour.snapTo(target);
      _corners.snapTo(target);
    } else {
      _colour.animateTo(target);
      _corners.animateTo(target);
    }
  }

  @override
  void dispose() {
    _colour.dispose();
    _corners.dispose();
    if (widget.reshapes) {
      _top.dispose();
      _bottom.dispose();
    }
    super.dispose();
  }

  /// [settingsSegmentShape] on the way from one place to the next.
  ShapeBorder _placeShape() {
    Radius corner(double edge) => Radius.lerp(
      const Radius.circular(SettingsMetrics.segmentInnerRadius),
      const Radius.circular(SettingsMetrics.segmentOuterRadius),
      edge.clamp(0.0, 1.0),
    )!;
    return RoundedRectangleBorder(
      borderRadius: BorderRadius.vertical(top: corner(_top.value), bottom: corner(_bottom.value)),
    );
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return AnimatedBuilder(
      animation: Listenable.merge([
        _colour.animation,
        _corners.animation,
        if (widget.reshapes) ...[_top.animation, _bottom.animation],
      ]),
      builder: (context, child) {
        final c = _colour.value.clamp(0.0, 1.0);
        final rest = widget.reshapes ? _placeShape() : settingsSegmentShape(widget.index, widget.count);
        const open = RoundedRectangleBorder(
          borderRadius: BorderRadius.all(Radius.circular(SettingsMetrics.segmentOuterRadius)),
        );
        final shape = ShapeBorder.lerp(rest, open, _corners.value.clamp(0.0, 1.0))!;
        // Under the bar the segment breaks up in the Scroll edge style (its
        // surface and icon, one print); its text fades (SeamFade).
        final segment = Semantics(
          selected: widget.selected ? true : null,
          child: SeamPrint(
            child: Stack(
              fit: StackFit.passthrough,
              children: [
                Positioned.fill(
                  child: SeamDissolve(
                    child: DecoratedBox(
                      decoration: ShapeDecoration(
                        color: Color.lerp(settingsRowColor(colors), settingsRowSelectedColor(colors), c),
                        shape: shape,
                      ),
                    ),
                  ),
                ),
                Material(type: MaterialType.transparency, shape: shape, clipBehavior: Clip.antiAlias, child: child),
              ],
            ),
          ),
        );
        if (!widget.reshapes) return segment;
        return Padding(
          padding: EdgeInsets.only(top: SettingsMetrics.segmentGap * (1 - _top.value.clamp(0.0, 1.0))),
          child: segment,
        );
      },
      child: widget.child,
    );
  }
}

/// The icon that leads a row: a plain line icon in a 40dp column.
class SettingsRowIcon extends StatelessWidget {
  const SettingsRowIcon({super.key, required this.icon});

  final IconData icon;

  @override
  Widget build(BuildContext context) => SizedBox.square(
        dimension: SettingsMetrics.rowIconBox,
        // Part of its segment's print: it breaks up with the surface.
        child: SeamDissolve(
          child: Icon(icon, size: SettingsMetrics.rowIcon, color: Theme.of(context).colorScheme.onSurfaceVariant),
        ),
      );
}

/// One row: icon, title over summary, an optional trailing control. With
/// [onTap] the whole row is the target.
class SettingsItem extends StatelessWidget {
  const SettingsItem({
    super.key,
    required this.title,
    this.icon,
    this.leading,
    this.summary,
    this.summaryShown,
    this.summaryDetail,
    this.summaryContent,
    this.onTap,
    this.trailing,
    this.semanticsRadio = false,
  });

  final String title;
  final IconData? icon;

  /// In place of [icon] (a radio).
  final Widget? leading;
  final String? summary;

  /// For a [summary] that comes and goes with the row's own switch: false folds
  /// it away and true opens it again. Null: it is simply there.
  final bool? summaryShown;
  final String? summaryDetail;

  /// A summary that isn't plain text (the AI row's service and tier, a MetaLine).
  final Widget? summaryContent;
  final VoidCallback? onTap;
  final Widget? trailing;

  /// A radio row reads as one control.
  final bool semanticsRadio;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final secondary = theme.textTheme.bodyMedium!.copyWith(color: colors.onSurfaceVariant);
    final summaryLine = summary == null
        ? null
        : SeamFade(
            fontSize: secondary.fontSize ?? 14,
            child: Text(summary!, style: secondary),
          );
    final lead = leading ?? (icon == null ? null : SettingsRowIcon(icon: icon!));
    final row = ConstrainedBox(
      constraints: const BoxConstraints(minHeight: SettingsMetrics.rowMinHeight),
      child: Padding(
        padding: const EdgeInsets.symmetric(
          horizontal: SettingsMetrics.rowPaddingHorizontal,
          vertical: SettingsMetrics.rowPaddingVertical,
        ),
        child: Row(
          children: [
            if (lead != null) ...[lead, const SizedBox(width: SettingsMetrics.rowIconGap)],
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: [
                  // Text fades into Settings' tide line (seamFade); the row's surface goes under it.
                  SeamFade(
                    fontSize: theme.textTheme.titleMedium!.fontSize ?? 16,
                    child: Text(title, style: theme.textTheme.titleMedium!.copyWith(color: colors.onSurface)),
                  ),
                  // Summaries wrap in full (Android main 2026-11-15): no mid-page truncation, and on a
                  // narrow phone two lines cut the longer ones short.
                  if (summary != null && summaryShown == null) ...[
                    const SizedBox(height: SettingsMetrics.rowTextGap),
                    summaryLine!,
                  ],
                  if (summaryShown != null)
                    SpringReveal(
                      visible: summaryShown!,
                      child: summaryLine == null
                          ? null
                          : Padding(
                              padding: const EdgeInsets.only(top: SettingsMetrics.rowTextGap),
                              child: summaryLine,
                            ),
                    ),
                  // The second line sits as far below the first as every line (SettingsItem's spacedBy(2.dp)).
                  if (summaryDetail != null) ...[
                    const SizedBox(height: SettingsMetrics.rowTextGap),
                    SeamFade(
                      fontSize: secondary.fontSize ?? 14,
                      child: Text(summaryDetail!, style: secondary),
                    ),
                  ],
                  if (summaryContent != null) ...[
                    const SizedBox(height: SettingsMetrics.rowTextGap),
                    SeamFade(fontSize: secondary.fontSize ?? 14, child: summaryContent!),
                  ],
                ],
              ),
            ),
            if (trailing != null) ...[const SizedBox(width: SettingsMetrics.rowTrailingGap), trailing!],
          ],
        ),
      ),
    );
    if (onTap == null) return row;
    return InkWell(
      onTap: onTap,
      child: semanticsRadio ? MergeSemantics(child: row) : row,
    );
  }
}

/// A short note in secondary container colour (InlineNotice).
class SettingsNotice extends StatelessWidget {
  const SettingsNotice({super.key, required this.text});

  final String text;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return DecoratedBox(
      decoration: ShapeDecoration(
        color: colors.secondaryContainer,
        shape: RoundedSuperellipseBorder(borderRadius: BorderRadius.circular(SettingsMetrics.noticeRadius)),
      ),
      child: Padding(
        padding: const EdgeInsets.symmetric(
          horizontal: SettingsMetrics.noticeHorizontal,
          vertical: SettingsMetrics.noticeVertical,
        ),
        child: Text(text, style: theme.textTheme.bodyMedium!.copyWith(color: colors.onSecondaryContainer)),
      ),
    );
  }
}

/// Fades [child] in and out on the effects spring, keeping its room.
class SpringFade extends StatefulWidget {
  const SpringFade({super.key, required this.visible, required this.child});

  final bool visible;
  final Widget child;

  @override
  State<SpringFade> createState() => _SpringFadeState();
}

class _SpringFadeState extends State<SpringFade> with SingleTickerProviderStateMixin {
  late final SpringValue _alpha = SpringValue(
    vsync: this,
    initial: widget.visible ? 1 : 0,
    spring: SettingsSprings.effects,
  );

  @override
  void didUpdateWidget(SpringFade old) {
    super.didUpdateWidget(old);
    if (old.visible == widget.visible) return;
    final target = widget.visible ? 1.0 : 0.0;
    if (MediaQuery.maybeDisableAnimationsOf(context) ?? false) {
      _alpha.snapTo(target);
    } else {
      _alpha.animateTo(target);
    }
  }

  @override
  void dispose() {
    _alpha.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
        animation: _alpha.animation,
        builder: (context, child) => Opacity(opacity: _alpha.value.clamp(0.0, 1.0), child: child),
        child: widget.child,
      );
}
