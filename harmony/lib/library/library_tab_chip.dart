import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/elastic_press.dart';
import '../ui/component/song_list_item.dart';

/// A view's own sub-views in Library's tab row (YOI-92, Android LibraryTabParts): Playlists' All | By You,
/// Albums' kinds, Favorites' groups, the Inbox's kinds. [labels] in order, [selected] the one in use, [onSelect]
/// what picking another does. Part 0 is always All, which the ✕ goes back to. [keys] name the parts for tests and
/// the tips' demos.
@immutable
class LibraryTabParts {
  const LibraryTabParts({
    required this.labels,
    required this.selected,
    required this.onSelect,
    required this.keys,
  });

  final List<String> labels;
  final int selected;
  final ValueChanged<int> onSelect;
  final List<String> keys;
}

/// The split pill's height and corners, and its parts' (M3 Expressive filter chips).
const double _splitCorner = 22;
const double _partHeight = 32;
const double _partGap = 2;
const double _partsInset = 6;

/// One of Library's view chips (YOI-92, Android LibraryTabChip): at rest the tonal chip; the one on takes the
/// ink (primary). The one on with [parts] grows into a split pill holding them — 专辑 › ✓全部 | 专辑 | 单曲与 EP —
/// its name, a ›, then each part as an M3 Expressive filter chip (32 high; the one in use a full pill in the ink
/// with a check), on the pill's primary container. The parts unfold and fold on the spatial spring; with reduced
/// motion they snap.
///
/// The name and the parts are each a tab to accessibility services: the name the view's (selected while it is
/// on; a tap turns it off again, as the chips do), the parts a group of their own.
class LibraryTabChip extends StatefulWidget {
  const LibraryTabChip({
    super.key,
    required this.label,
    required this.selected,
    required this.onTap,
    this.parts,
    this.trailing,
  });

  final String label;
  final bool selected;
  final VoidCallback onTap;
  final LibraryTabParts? parts;

  /// Drawn after the name, inside the chip (the Inbox's full mark).
  final Widget? trailing;

  @override
  State<LibraryTabChip> createState() => _LibraryTabChipState();
}

class _LibraryTabChipState extends State<LibraryTabChip> with TickerProviderStateMixin {
  /// 0 at rest, 1 the ink, 2 the split pill's container.
  late final SpringValue _tone = SpringValue(vsync: this, initial: _toneOf(widget), spring: YoinSprings.defaultEffects);
  late final SpringValue _corner = SpringValue(
    vsync: this,
    initial: _split(widget) ? _splitCorner : LibraryTokens.chipCorner,
    spring: YoinSprings.standardDefaultSpatial,
  );

  /// The parts last shown stay while they fold away.
  LibraryTabParts? _shownParts;

  static bool _split(LibraryTabChip w) => w.selected && w.parts != null;

  static double _toneOf(LibraryTabChip w) => _split(w) ? 2 : (w.selected ? 1 : 0);

  @override
  void initState() {
    super.initState();
    _shownParts = widget.parts;
  }

  @override
  void didUpdateWidget(LibraryTabChip old) {
    super.didUpdateWidget(old);
    if (widget.parts != null) _shownParts = widget.parts;
    final reduce = MediaQuery.maybeDisableAnimationsOf(context) ?? false;
    _tone.animateTo(_toneOf(widget));
    final corner = _split(widget) ? _splitCorner : LibraryTokens.chipCorner;
    reduce ? _corner.snapTo(corner) : _corner.animateTo(corner);
  }

  @override
  void dispose() {
    _tone.dispose();
    _corner.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final style = Theme.of(context).textTheme.labelLarge;
    final split = _split(widget);
    final reduce = MediaQuery.maybeDisableAnimationsOf(context) ?? false;
    return AnimatedBuilder(
      animation: Listenable.merge([_tone.animation, _corner.animation]),
      builder: (context, _) {
        final t = _tone.value.clamp(0.0, 2.0);
        final container = t <= 1
            ? Color.lerp(colors.surfaceContainerHigh, colors.primary, t)!
            : Color.lerp(colors.primary, colors.primaryContainer, t - 1)!;
        final content = t <= 1
            ? Color.lerp(colors.onSurfaceVariant, colors.onPrimary, t)!
            : Color.lerp(colors.onPrimary, colors.onPrimaryContainer, t - 1)!;
        final trailing = widget.trailing;
        // The trailing mark (the Inbox's full "!") keeps a node of its own beside the name's.
        final name = Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Semantics(
              selected: widget.selected,
              button: true,
              child: ElasticPress(
                onTap: widget.onTap,
                child: Container(
                  constraints: const BoxConstraints(minHeight: LibraryTokens.chipHeight),
                  padding: EdgeInsetsDirectional.only(
                    start: LibraryTokens.chipPaddingH,
                    end: split ? 4 : (trailing != null ? 4 : LibraryTokens.chipPaddingH),
                  ),
                  alignment: Alignment.center,
                  child: Text(
                    widget.label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: style?.copyWith(color: content, fontWeight: split ? FontWeight.w600 : null),
                  ),
                ),
              ),
            ),
            if (trailing != null) Padding(padding: EdgeInsetsDirectional.only(end: split ? 4 : 8), child: trailing),
          ],
        );
        final parts = _shownParts;
        final partsRow = parts == null ? null : _PartsRow(parts: parts, ink: content);
        return DecoratedBox(
          decoration: ShapeDecoration(
            color: container,
            shape: RoundedSuperellipseBorder(borderRadius: BorderRadius.circular(_corner.value)),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              name,
              // There before the first parts are: a reveal that came with them would start out open.
              if (reduce)
                split ? partsRow! : const SizedBox.shrink()
              else
                HorizontalSpringReveal(visible: split, child: partsRow ?? const SizedBox.shrink()),
            ],
          ),
        );
      },
    );
  }
}

/// The pill's parts after a ›: M3 Expressive filter chips, the one in use in the ink with a check.
class _PartsRow extends StatelessWidget {
  const _PartsRow({required this.parts, required this.ink});

  final LibraryTabParts parts;
  final Color ink;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsetsDirectional.only(end: _partsInset),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          ExcludeSemantics(child: Icon(YoinSymbols.chevronRight, size: 18, color: ink)),
          const SizedBox(width: _partGap),
          for (final (i, label) in parts.labels.indexed) ...[
            if (i > 0) const SizedBox(width: _partGap),
            Semantics(
              key: ValueKey(i < parts.keys.length ? parts.keys[i] : 'library-part-$i'),
              selected: i == parts.selected,
              button: true,
              child: Builder(
                builder: (part) => ElasticPress(
                  onTap: () {
                    if (i != parts.selected) parts.onSelect(i);
                    // A part picked comes whole into the row's view (a phone's Inbox pill is wider than the row).
                    Scrollable.ensureVisible(
                      part,
                      duration: const Duration(milliseconds: 300),
                      curve: Curves.easeOutCubic,
                      alignmentPolicy: ScrollPositionAlignmentPolicy.keepVisibleAtEnd,
                    );
                  },
                  child: _Part(label: label, on: i == parts.selected, ink: ink),
                ),
              ),
            ),
          ],
        ],
      ),
    );
  }
}

/// One part: the one in use fills with the ink and its check unfolds before the name, pushing the ones after it along.
class _Part extends StatelessWidget {
  const _Part({required this.label, required this.on, required this.ink});

  static const _check = 18.0;
  static const _checkGap = 8.0;

  final String label;
  final bool on;
  final Color ink;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final style = Theme.of(context).textTheme.labelLarge;
    final reduce = MediaQuery.maybeDisableAnimationsOf(context) ?? false;
    final check = Padding(
      padding: const EdgeInsetsDirectional.only(end: _checkGap),
      child: Icon(YoinSymbols.check, size: _check, color: colors.onPrimary),
    );
    return SpringColorBuilder(
      color: on ? colors.primary : colors.primary.withValues(alpha: 0),
      builder: (fill) => Container(
        height: _partHeight,
        padding: const EdgeInsetsDirectional.only(start: 8, end: 16),
        decoration: ShapeDecoration(color: fill, shape: const StadiumBorder()),
        alignment: Alignment.center,
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            if (reduce) ...[if (on) check else const SizedBox(width: 8)] else ...[
              HorizontalSpringReveal(visible: !on, child: const SizedBox(width: 8)),
              HorizontalSpringReveal(visible: on, child: check),
            ],
            Text(label, maxLines: 1, style: style?.copyWith(color: Color.lerp(ink, colors.onPrimary, fill.a))),
          ],
        ),
      ),
    );
  }
}
