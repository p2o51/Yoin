import 'dart:ui' show lerpDouble;

import 'package:flutter/material.dart';

import '../theme/tokens.dart';
import '../ui/component/elastic_press.dart';

// Text never travels (owner review 2026-12-02: no text on text mid-morph). Mid-morph the cells cross
// each other's paths, so the labels leave in the first part of the morph and come back in the last, the
// covers alone carrying the motion between. Both ways: progress runs 0 → 1 to the list and 1 → 0 back.

const double _textLeave = 0.3;
const double _subtitleLeave = 0.25;

/// The title: out over the first [_textLeave] of the way, back over the last (Android titleAlpha).
double libraryTitleAlpha(double progress) {
  final p = progress.clamp(0.0, 1.0);
  return (1 - p / _textLeave).clamp(0.0, 1.0) + ((p - (1 - _textLeave)) / _textLeave).clamp(0.0, 1.0);
}

/// The grid's title alone, as it leaves (the half of [libraryTitleAlpha] before the middle).
double libraryGridTitleAlpha(double progress) => (1 - progress.clamp(0.0, 1.0) / _textLeave).clamp(0.0, 1.0);

/// The list's title alone, as it comes back.
double libraryListTitleAlpha(double progress) =>
    ((progress.clamp(0.0, 1.0) - (1 - _textLeave)) / _textLeave).clamp(0.0, 1.0);

/// The grid's subtitle, gone sooner than the title (Android gridOnlyAlpha).
double libraryGridOnlyAlpha(double progress) => (1 - progress / _subtitleLeave).clamp(0.0, 1.0);

/// The list's subtitle and end marks, back later than the title (Android listOnlyAlpha).
double libraryListOnlyAlpha(double progress) => ((progress - (1 - _subtitleLeave)) / _subtitleLeave).clamp(0.0, 1.0);

/// A collection cell that is a grid card and a list row at once (Android LibraryMorphCell): [progress] 0
/// draws the card (artwork [gridWidth] square, [title] and [gridSubtitle] under it), 1 the row (a
/// [LibraryTokens.listThumb] artwork, [title] and [listSubtitle] beside it, [trailing] at the row's
/// end). Between the two the artwork shrinks or grows in place while the labels fade out and back in;
/// the collection carries the cell to its new slot meanwhile, on the same spring, so the cover is seen
/// to travel and resize as one thing.
///
/// The cell takes the size of the layout it is in ([list]); what lies past it mid-morph draws
/// unclipped. The artwork is always laid out at [gridWidth] and scaled, so a cover is decoded once at
/// one size whichever layout shows it, and never re-read mid-morph.
class LibraryMorphCell extends StatelessWidget {
  const LibraryMorphCell({
    super.key,
    required this.progress,
    required this.list,
    required this.gridWidth,
    required this.rowWidth,
    required this.artwork,
    required this.title,
    required this.onTap,
    this.onLongPress,
    this.semanticsLabel,
    this.centered = false,
    this.gridSubtitle,
    this.listSubtitle,
    this.trailing,
  });

  final Animation<double> progress;

  /// The layout the cell is laid out in now.
  final bool list;

  /// A grid cell's width (its cover's side there), and a list row's.
  final double gridWidth;
  final double rowWidth;

  final Widget artwork;
  final Widget title;
  final Widget? gridSubtitle;
  final Widget? listSubtitle;
  final Widget? trailing;

  /// The grid card centres its labels (an artist under the round portrait).
  final bool centered;

  final VoidCallback onTap;
  final VoidCallback? onLongPress;
  final String? semanticsLabel;

  @override
  Widget build(BuildContext context) {
    final art = SizedBox.square(dimension: gridWidth, child: artwork);
    return ElasticPress(
      onTap: onTap,
      onLongPress: onLongPress,
      semanticsLabel: semanticsLabel,
      child: AnimatedBuilder(
        animation: progress,
        builder: (context, _) {
          // A bouncy spring may overshoot a little either way: the cell follows it, within reason.
          final p = progress.value.clamp(-0.2, 1.2);
          const thumb = LibraryTokens.listThumb;
          final side = lerpDouble(gridWidth, thumb, p)!.clamp(1.0, double.infinity);
          final listStart = side + LibraryTokens.listTextGap;
          final listWidth = (rowWidth - listStart).clamp(0.0, double.infinity);
          final gridTitle = libraryGridTitleAlpha(p);
          final listTitle = libraryListTitleAlpha(p);
          final gridOnly = libraryGridOnlyAlpha(p);
          final listOnly = libraryListOnlyAlpha(p);
          return Stack(
            clipBehavior: Clip.none,
            children: [
              PositionedDirectional(
                start: 0,
                top: 0,
                width: side,
                height: side,
                child: FittedBox(fit: BoxFit.fill, child: art),
              ),
              if (gridTitle > 0 || gridOnly > 0)
                PositionedDirectional(
                  start: 0,
                  top: side + LibraryTokens.coverToTitle,
                  width: gridWidth,
                  child: ExcludeSemantics(
                    excluding: list,
                    child: Column(
                      crossAxisAlignment: centered ? CrossAxisAlignment.center : CrossAxisAlignment.start,
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        _Fade(gridTitle, title),
                        if (gridSubtitle != null) _Fade(gridOnly, gridSubtitle!),
                      ],
                    ),
                  ),
                ),
              if (listTitle > 0 || listOnly > 0)
                PositionedDirectional(
                  start: listStart,
                  top: 0,
                  width: listWidth,
                  // Centred on the artwork; never shorter than a row (an overshooting spring).
                  height: side < thumb ? thumb : side,
                  child: ExcludeSemantics(
                    excluding: !list,
                    child: Row(
                      children: [
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            mainAxisAlignment: MainAxisAlignment.center,
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              _Fade(listTitle, title),
                              if (listSubtitle != null) _Fade(listOnly, listSubtitle!),
                            ],
                          ),
                        ),
                        if (trailing != null) ...[
                          const SizedBox(width: LibraryTokens.listTrailingGap),
                          _Fade(listOnly, trailing!),
                        ],
                      ],
                    ),
                  ),
                ),
            ],
          );
        },
      ),
    );
  }
}

class _Fade extends StatelessWidget {
  const _Fade(this.opacity, this.child);

  final double opacity;
  final Widget child;

  @override
  Widget build(BuildContext context) => Opacity(opacity: opacity, child: child);
}
