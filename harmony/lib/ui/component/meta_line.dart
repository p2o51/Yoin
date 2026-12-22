import 'dart:math' as math;

import 'package:flutter/foundation.dart' show precisionErrorTolerance;
import 'package:flutter/material.dart';

import '../../data/release/release_marks.dart';
import '../../theme/tokens.dart';
import 'component_strings.dart';
import 'explicit_badge.dart';

/// One group of a [MetaLine] (component/MetaLine.kt).
sealed class MetaGroup {
  const MetaGroup();
}

/// Plain text in the line's ink. With [onTap] it is a link (the album header's artist): no ripple,
/// underlined while pressed like the flowing track titles; [onTapLabel] is what a screen reader says it
/// does. [onTap] gets the link's global rect, for a menu anchored under it.
final class MetaPlain extends MetaGroup {
  const MetaPlain(this.text, {this.onTap, this.onTapLabel});
  final String text;
  final void Function(Rect anchor)? onTap;
  final String? onTapLabel;
}

/// Text at [MetaLineTokens.mutedAlpha].
final class MetaMuted extends MetaGroup {
  const MetaMuted(this.text);
  final String text;
}

/// A kind word ("Album", "Playlist") in [color] (the page accent / primary).
final class MetaKind extends MetaGroup {
  const MetaKind(this.text, {this.color});
  final String text;
  final Color? color;
}

/// A number and its unit: the value Medium-weight tabular, the unit muted, 4dp apart.
final class MetaStat extends MetaGroup {
  const MetaStat(this.value, this.unit);
  final String value;
  final String unit;
}

/// Several measures read as one group, a word space apart: a length ("1h 16min", "1 小时 16 分钟";
/// Android MetaGroup.Stats). [flush] sets each unit against its number with no gap (the compact Latin
/// h / min, owner 2026-11-27: "1 h 16 min" read as four words); a unit in words keeps its gap.
///
/// A [MetaStat] whose [value] is the whole group as text, so a meta row that knows only single stats
/// still shows it.
final class MetaStats extends MetaStat {
  const MetaStats(this.parts, {this.flush = false}) : super('', '');

  final List<MetaStat> parts;
  final bool flush;

  @override
  String get value => [for (final p in parts) flush ? '${p.value}${p.unit}' : '${p.value} ${p.unit}'.trim()].join(' ');
}

/// A length as one [MetaStats]: hours and minutes ("1h 16min"; the minutes left out on the hour, "2h"),
/// or minutes alone under an hour ("44min", "0min" under a minute). Seconds are dropped. The units sit
/// flush when both are Latin abbreviations ([unitSetsFlush]); 小时 / 分钟 keep the gap ("1 小时 16 分钟").
/// Android durationMetaGroup.
MetaStats durationMetaGroup(int seconds, {required String hourUnit, required String minuteUnit}) {
  final totalMinutes = (seconds < 0 ? 0 : seconds) ~/ 60;
  final hours = totalMinutes ~/ 60;
  final minutes = totalMinutes % 60;
  return MetaStats(
    [if (hours > 0) MetaStat('$hours', hourUnit), if (minutes > 0 || hours == 0) MetaStat('$minutes', minuteUnit)],
    flush: unitSetsFlush(hourUnit) && unitSetsFlush(minuteUnit),
  );
}

/// A unit that sits against its number: an abbreviation in Latin letters ("h", "min"), not a word in
/// another script (Android unitSetsFlush).
bool unitSetsFlush(String unit) => unit.isNotEmpty && RegExp(r'^[A-Za-z]+$').hasMatch(unit);

/// What a [MetaLine] does with groups that don't all fit (Android MetaOverflow).
enum MetaOverflow {
  /// Whole groups drop from the end ("12 tracks  44 min" loses the minutes); the first ends in an ellipsis.
  dropTrailing,

  /// For a pair of names (a song row's artist and album): the text groups share the width and each ends in an
  /// ellipsis, the first with up to 3/5 of it. A later group squeezed under [MetaLineTokens.shareMinWidth]
  /// drops instead of showing a lone "…". Counts and kinds keep their width.
  share,
}

/// The widths a [MetaOverflow.share] line gives its groups; 0 = dropped (metaLineShareWidths). Every group has
/// its [natural] width when they all fit. Otherwise the [fixed] ones keep theirs and the others split the rest
/// by weight, the first 3 and each later one 2: one shorter than its share keeps its natural width and hands
/// the difference on, so a short album beside a long artist shows whole. A later group left under [minShare]
/// drops from the end and the line is shared again; the first never drops, only cut to the line.
List<double> metaLineShareWidths({
  required List<double> natural,
  required List<bool> fixed,
  required double gap,
  required double maxWidth,
  required double minShare,
}) {
  if (maxWidth <= 0) return List.filled(natural.length, 0);
  for (var count = natural.length; count > 0; count--) {
    final widths = _shareAmong(natural.sublist(0, count), fixed, gap, maxWidth);
    final starved =
        // Groups that keep their width can still be too wide together.
        widths.fold<double>(gap * (count - 1), (sum, w) => sum + w) > maxWidth + precisionErrorTolerance ||
        [for (var i = 1; i < count; i++) i].any((i) => widths[i] <= 0 || widths[i] < math.min(minShare, natural[i]));
    if (starved && count > 1) continue;
    return [for (final w in widths) math.min(w, maxWidth), ...List.filled(natural.length - count, 0)];
  }
  return const [];
}

List<double> _shareAmong(List<double> natural, List<bool> fixed, double gap, double maxWidth) {
  final gaps = gap * (natural.length - 1);
  if (natural.fold<double>(gaps, (sum, w) => sum + w) <= maxWidth) return natural;
  final widths = [...natural];
  final open = [
    for (var i = 0; i < natural.length; i++)
      if (!fixed[i]) i,
  ];
  var room = maxWidth - gaps;
  for (var i = 0; i < natural.length; i++) {
    if (fixed[i]) room -= natural[i];
  }
  final lead = open.firstOrNull;
  int weight(int i) => i == lead ? MetaLineTokens.shareLeadWeight : MetaLineTokens.shareTrailWeight;
  // Water-filling: whoever needs less than its share takes only what it needs.
  while (open.isNotEmpty) {
    final weights = open.fold(0, (sum, i) => sum + weight(i));
    final share = math.max(0.0, room);
    final satisfied = [
      for (final i in open)
        if (natural[i] * weights <= share * weight(i)) i,
    ];
    if (satisfied.isEmpty) {
      for (final i in open) {
        widths[i] = share * weight(i) / weights;
      }
      break;
    }
    for (final i in satisfied) {
      room -= natural[i];
      open.remove(i);
    }
  }
  return widths;
}

/// Groups separated by a 12dp gap — never a dot. When they don't all fit, [overflow] says what gives.
class MetaLine extends StatelessWidget {
  const MetaLine({
    super.key,
    required this.groups,
    this.style,
    this.color,
    this.centered = false,
    this.overflow = MetaOverflow.dropTrailing,
  });

  final List<MetaGroup> groups;
  final TextStyle? style;
  final Color? color;

  /// Sit centred in the width (a centred card's artist line) instead of at the start.
  final bool centered;

  final MetaOverflow overflow;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final base = (style ?? theme.textTheme.bodySmall!).copyWith(color: color ?? theme.colorScheme.onSurfaceVariant);
    final ink = base.color!;
    if (groups.isEmpty) return const SizedBox.shrink();
    // Every group (and a stat's value and unit) is its own Text, and a Chinese run takes the CJK fallback
    // font's metrics while digits keep Google Sans Flex's, so centred in the line they could sit at
    // different heights (Android MetaLine, PR #310). One line box for all of them, Google Sans Flex's: the
    // groups share one baseline and the line keeps its height (a baseline-aligned row would grow by the
    // fonts' difference and overflow a header sized to the line).
    final strut = StrutStyle.fromTextStyle(base, forceStrutHeight: true);
    // Each group as plain spans (a stat is two: value, then its unit 4dp later; a flush unit rides in its
    // number's span).
    final parts = [for (final g in groups) _spans(g, base, ink, theme.colorScheme.primary)];
    return LayoutBuilder(
      builder: (context, constraints) {
        final scaler = MediaQuery.textScalerOf(context);
        final direction = Directionality.of(context);
        double measure(TextSpan s) =>
            (TextPainter(text: s, textDirection: direction, textScaler: scaler, maxLines: 1)..layout()).width;
        final widths = [
          for (final p in parts)
            p.fold<double>(0, (sum, s) => sum + measure(s)) + (p.length - 1) * MetaLineTokens.innerGap,
        ];
        var count = 1;
        var used = widths.first;
        while (count < parts.length && used + MetaLineTokens.groupGap + widths[count] <= constraints.maxWidth) {
          used += MetaLineTokens.groupGap + widths[count];
          count++;
        }
        Widget group(MetaGroup g, List<TextSpan> spans, {bool flexible = false}) {
          if (g case MetaPlain(:final onTap?, :final onTapLabel)) {
            return _MetaLink(span: spans.single, style: base, strut: strut, label: onTapLabel, onTap: onTap);
          }
          if (spans.length == 1) {
            return Text.rich(
              spans.single,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: base,
              strutStyle: strut,
            );
          }
          final children = <Widget>[
            for (final (i, s) in spans.indexed) ...[
              if (i > 0) const SizedBox(width: MetaLineTokens.innerGap),
              if (flexible && i == 0)
                Flexible(
                  child: Text.rich(s, maxLines: 1, overflow: TextOverflow.ellipsis, style: base, strutStyle: strut),
                )
              else
                Text.rich(s, maxLines: 1, style: base, strutStyle: strut),
            ],
          ];
          return Row(mainAxisSize: MainAxisSize.min, children: children);
        }

        final alignment = centered ? MainAxisAlignment.center : MainAxisAlignment.start;
        if (overflow == MetaOverflow.share && count < parts.length) {
          final shared = metaLineShareWidths(
            natural: widths,
            fixed: [for (final g in groups) g is! MetaPlain && g is! MetaMuted],
            gap: MetaLineTokens.groupGap,
            maxWidth: constraints.maxWidth,
            minShare: MetaLineTokens.shareMinWidth,
          );
          return Row(
            mainAxisAlignment: alignment,
            children: [
              for (final (i, width) in shared.indexed)
                if (width > 0) ...[
                  if (i > 0) const SizedBox(width: MetaLineTokens.groupGap),
                  ConstrainedBox(
                    constraints: BoxConstraints(maxWidth: width),
                    child: group(groups[i], parts[i], flexible: i == 0),
                  ),
                ],
            ],
          );
        }
        return Row(
          mainAxisAlignment: alignment,
          children: [
            Flexible(child: group(groups.first, parts.first, flexible: true)),
            for (var i = 1; i < count; i++) ...[
              const SizedBox(width: MetaLineTokens.groupGap),
              group(groups[i], parts[i]),
            ],
          ],
        );
      },
    );
  }

  static List<TextSpan> _spans(MetaGroup g, TextStyle base, Color ink, Color primary) {
    final muted = base.copyWith(color: ink.withValues(alpha: ink.a * MetaLineTokens.mutedAlpha));
    return switch (g) {
      MetaPlain(:final text) => [TextSpan(text: text, style: base)],
      MetaMuted(:final text) => [TextSpan(text: text, style: muted)],
      MetaKind(:final text, :final color) => [
        TextSpan(
          text: text,
          style: base.copyWith(color: color ?? primary),
        ),
      ],
      // A word space (the inner gap) between the measures; a flush unit is in its number's span.
      MetaStats(:final parts, :final flush) => [
        for (final p in parts)
          if (flush && p.unit.isNotEmpty)
            TextSpan(children: [_value(p.value, base), TextSpan(text: p.unit, style: muted)])
          else ...[
            _value(p.value, base),
            if (p.unit.isNotEmpty) TextSpan(text: p.unit, style: muted),
          ],
      ],
      MetaStat(:final value, :final unit) => [
        _value(value, base),
        // A bare value (a position) has no unit, and no gap for one.
        if (unit.isNotEmpty) TextSpan(text: unit, style: muted),
      ],
    };
  }

  static TextSpan _value(String value, TextStyle base) => TextSpan(
    text: value,
    style: base.copyWith(
      fontWeight: FontWeight.w500,
      fontVariations: _withWeight(base.fontVariations, 500),
      fontFeatures: const [FontFeature.tabularFigures()],
    ),
  );

  static List<FontVariation> _withWeight(List<FontVariation>? vars, double weight) => [
    for (final v in vars ?? const <FontVariation>[])
      if (v.axis != 'wght') v,
    FontVariation.weight(weight),
  ];
}

/// A [MetaPlain] link: the text underlined while pressed, no ripple (the flowing track titles'
/// press), a click cursor under a pointer; a button to a screen reader, [label] its action.
class _MetaLink extends StatefulWidget {
  const _MetaLink({required this.span, required this.style, required this.strut, required this.onTap, this.label});

  final TextSpan span;
  final TextStyle style;
  final StrutStyle strut;
  final void Function(Rect anchor) onTap;
  final String? label;

  @override
  State<_MetaLink> createState() => _MetaLinkState();
}

class _MetaLinkState extends State<_MetaLink> {
  bool _pressed = false;

  void _press(bool pressed) {
    if (_pressed != pressed) setState(() => _pressed = pressed);
  }

  void _tap() {
    final box = context.findRenderObject();
    if (box is! RenderBox || !box.hasSize) return;
    widget.onTap(box.localToGlobal(Offset.zero) & box.size);
  }

  @override
  Widget build(BuildContext context) {
    final span = widget.span;
    final ink = span.style?.color ?? widget.style.color;
    final underline = _pressed ? TextDecoration.underline : TextDecoration.none;
    return Semantics(
      container: true,
      button: true,
      onTapHint: widget.label,
      onTap: _tap,
      child: MouseRegion(
        cursor: SystemMouseCursors.click,
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          excludeFromSemantics: true,
          onTapDown: (_) => _press(true),
          onTapUp: (_) => _press(false),
          onTapCancel: () => _press(false),
          onTap: _tap,
          child: Text.rich(
            TextSpan(
              text: span.text,
              children: span.children,
              style: (span.style ?? widget.style).copyWith(decoration: underline, decorationColor: ink),
            ),
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: widget.style,
            strutStyle: widget.strut,
          ),
        ),
      ),
    );
  }
}

/// The album version as a tag after a title (component/AlbumVersionTitle.kt):
/// rounded 6, secondaryContainer / onSecondaryContainer, labelSmall, h6 v1.
class AlbumVersionTag extends StatelessWidget {
  const AlbumVersionTag(this.version, {super.key, this.style});

  final String version;
  final TextStyle? style;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return DecoratedBox(
      decoration: ShapeDecoration(
        color: colors.secondaryContainer,
        shape: RoundedSuperellipseBorder(borderRadius: BorderRadius.circular(6)),
      ),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 1),
        child: Text(
          version,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: (style ?? Theme.of(context).textTheme.labelSmall)?.copyWith(color: colors.onSecondaryContainer),
        ),
      ),
    );
  }
}

/// The album name without the " (version)" a server appends to it
/// (Navidrome's Subsonic.AppendAlbumVersion), for where the version is shown
/// beside it as a tag; [name] itself unless it ends exactly so
/// (albumNameWithoutVersion).
String albumTitleWithoutVersion(String name, String? version) {
  final v = version?.trim();
  if (v == null || v.isEmpty) return name;
  final suffix = ' ($v)';
  if (!name.endsWith(suffix)) return name;
  final stripped = name.substring(0, name.length - suffix.length).trimRight();
  return stripped.isEmpty ? name : stripped;
}

/// [title] (a one-line name, drawn in [nameStyle]) with [tag] right after
/// its last character (AlbumVersionTitle.kt). The name comes first: it keeps
/// its whole width up to half the row, and a long version ("Deluxe Edition")
/// on a narrow card takes at most what is left and is cut short itself, so
/// the row never shows only the tag.
class VersionTitleRow extends StatelessWidget {
  const VersionTitleRow({
    super.key,
    required this.name,
    required this.nameStyle,
    required this.title,
    required this.tag,
    this.gap = AlbumVersionTagTokens.gap,
    this.explicit = false,
  });

  /// [name] as one ellipsized line in [nameStyle], then [version] (when
  /// there is one) as an [AlbumVersionTag] after it, then the Explicit "E"
  /// when [explicit] (AlbumVersionTitle's explicit).
  static Widget orTitle({
    Key? key,
    required String name,
    required TextStyle nameStyle,
    String? version,
    double gap = AlbumVersionTagTokens.gap,
    bool explicit = false,
  }) {
    final title = Text(name, maxLines: 1, overflow: TextOverflow.ellipsis, softWrap: false, style: nameStyle);
    final v = version?.trim();
    if (v == null || v.isEmpty) {
      return KeyedSubtree(
        key: key,
        child: ExplicitTitle(text: name, explicit: explicit, style: nameStyle, child: title),
      );
    }
    return VersionTitleRow(
      key: key,
      name: name,
      nameStyle: nameStyle,
      title: title,
      tag: AlbumVersionTag(v),
      gap: gap,
      explicit: explicit,
    );
  }

  /// The text [title] draws, measured with [nameStyle].
  final String name;
  final TextStyle nameStyle;
  final Widget title;
  final Widget tag;
  final double gap;

  /// The release is marked explicit: the "E" follows the tag, never cut (the name and its tag share what
  /// it leaves).
  final bool explicit;

  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, constraints) {
      final fontSize = explicitTitleFontSize(context, nameStyle);
      final badgeGap = ReleaseMarks.badgeGap(fontSize).toDouble();
      final badgeRoom = explicit ? ReleaseMarks.badgeSide(fontSize) + badgeGap : 0.0;
      final tagMax = constraints.hasBoundedWidth
          ? versionTagMaxWidth(
              rowWidth: math.max(0, constraints.maxWidth - badgeRoom),
              nameWidth: _measure(context),
              gap: gap,
            )
          : double.infinity;
      final row = Row(
        crossAxisAlignment: explicit ? CrossAxisAlignment.baseline : CrossAxisAlignment.center,
        textBaseline: TextBaseline.alphabetic,
        children: [
          Flexible(child: title),
          SizedBox(width: gap),
          ConstrainedBox(constraints: BoxConstraints(maxWidth: tagMax), child: tag),
          if (explicit) ...[
            SizedBox(width: badgeGap),
            ExplicitBadge(textStyle: nameStyle, describe: false),
          ],
        ],
      );
      if (!explicit) return row;
      return Semantics(
        label: '$name, ${ComponentStrings.of(context).explicitBadge}',
        excludeSemantics: true,
        child: row,
      );
    },
  );

  double _measure(BuildContext context) {
    final painter = TextPainter(
      text: TextSpan(text: name, style: DefaultTextStyle.of(context).style.merge(nameStyle)),
      textDirection: Directionality.of(context),
      textScaler: MediaQuery.textScalerOf(context),
      maxLines: 1,
    )..layout();
    // +1: the measured width is rounded down; a pixel less would ellipsize.
    final width = painter.width.ceilToDouble() + 1;
    painter.dispose();
    return width;
  }
}

/// How wide a version tag may be in a row [rowWidth] wide whose name needs
/// [nameWidth]: what the name leaves, the name keeping at least half.
double versionTagMaxWidth({required double rowWidth, required double nameWidth, required double gap}) {
  final nameRoom = nameWidth < rowWidth / 2 ? nameWidth : rowWidth / 2;
  final room = rowWidth - nameRoom - gap;
  return room < 0 ? 0 : room;
}

/// m:ss (h:mm:ss past an hour).
String formatTrackDuration(int? seconds) {
  if (seconds == null || seconds < 0) return '';
  final h = seconds ~/ 3600;
  final m = (seconds % 3600) ~/ 60;
  final s = (seconds % 60).toString().padLeft(2, '0');
  return h > 0 ? '$h:${m.toString().padLeft(2, '0')}:$s' : '$m:$s';
}
