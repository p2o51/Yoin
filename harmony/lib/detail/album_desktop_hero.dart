import 'dart:math' as math;

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';

import '../ui/component/meta_line.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/cover_art.dart';
import 'album_detail_view_model.dart';
import 'album_hero_marks.dart';

/// The cover and the album's own blocks (score, last play, comment) above the list, scrolling with it: side by side
/// where the list is wide, under a smaller cover where it is narrow (the scrapbook open beside it). A sliver.
///
/// The list's width runs through the change (the scrapbook slides in), so the form follows where the list will rest
/// ([restingWidth]), and every piece travels to its new place on one spring. The songs under it don't move with it:
/// the page scrolls by what the hero gains or gives back, so the song that was clicked stays under the pointer.
class AlbumDesktopHero extends StatefulWidget {
  const AlbumDesktopHero({
    super.key,
    required this.state,
    required this.coverUrl,
    required this.restingWidth,
    required this.holdSongs,
  });

  final AlbumDetailContent state;
  final String? coverUrl;

  /// The list's width once nothing slides.
  final double restingWidth;

  /// The songs keep their place even from the top of the page (one of them opened the scrapbook). Otherwise they do
  /// only once the page is scrolled.
  final bool holdSongs;

  @override
  State<AlbumDesktopHero> createState() => _AlbumDesktopHeroState();
}

class _AlbumDesktopHeroState extends State<AlbumDesktopHero> with SingleTickerProviderStateMixin {
  late final SpringValue _stack = SpringValue(
    vsync: this,
    initial: _stacked ? 1 : 0,
    spring: YoinSprings.defaultSpatial,
  );

  /// The width each form last rested at: what the pieces are laid out for while they travel.
  late double _rowWidth = widget.restingWidth;
  late double _stackWidth = widget.restingWidth;

  bool get _stacked => widget.restingWidth < DesktopShellTokens.albumHeroRowMinWidth;

  @override
  void initState() {
    super.initState();
    _stack;
  }

  @override
  void didUpdateWidget(AlbumDesktopHero oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (_stacked) {
      _stackWidth = widget.restingWidth;
    } else {
      _rowWidth = widget.restingWidth;
    }
    final target = _stacked ? 1.0 : 0.0;
    if (MediaQuery.disableAnimationsOf(context)) {
      if (_stack.value != target) _stack.snapTo(target);
    } else {
      _stack.animateTo(target);
    }
  }

  @override
  void dispose() {
    _stack.dispose();
    super.dispose();
  }

  /// A way that crosses the cover (the words) or the emblem (the key): it fades before it gets there and comes back
  /// past it.
  Widget _outOfSightOnTheWay(Widget child) => AnimatedBuilder(
    animation: _stack.animation,
    child: child,
    builder: (context, child) => Opacity(
      opacity: math.max(1 - _stack.value / _wordsGoneAt, (_stack.value - _wordsBackAt) / (1 - _wordsBackAt)).clamp(0, 1),
      child: child,
    ),
  );

  @override
  Widget build(BuildContext context) {
    final album = widget.state.album;
    return _HeldSongsSliver(
      stack: _stack.animation,
      hold: widget.holdSongs,
      child: Padding(
        padding: const EdgeInsets.only(bottom: DesktopShellTokens.albumHeroBottom),
        child: AlbumHeroMetaBlocks(
          albumId: album.id,
          starred: album.isStarred,
          albumName: albumTitleWithoutVersion(album.name, album.version),
          coverUrl: widget.coverUrl,
          stack: _stack.animation,
          arrange: (lastPlay, keep, emblem, comment) => _HeroPieces(
            stack: _stack.animation,
            rowWidth: _rowWidth,
            stackWidth: _stackWidth,
            textDirection: Directionality.of(context),
            children: [
              AnimatedBuilder(
                animation: _stack.animation,
                builder: (context, _) => CoverArt(
                  cover: album.coverArt,
                  size: _lerp(DesktopShellTokens.albumCover, DesktopShellTokens.albumCoverStacked, _stack.value),
                  radius: DesktopShellTokens.albumCoverRadius,
                  requestSize: DesktopShellTokens.albumCoverRequest,
                ),
              ),
              _outOfSightOnTheWay(lastPlay),
              // Before the emblem on the row, after it under the cover: its way crosses the emblem.
              _outOfSightOnTheWay(keep),
              emblem,
              _outOfSightOnTheWay(comment),
            ],
          ),
        ),
      ),
    );
  }
}

/// How far along the way the words are gone, and from where they come back.
const _wordsGoneAt = 0.15;
const _wordsBackAt = 0.7;

double _lerp(double a, double b, double t) => a + (b - a) * t;

/// Cover, last play, key, emblem, comment: from the row form ([stack] 0) to the stacked one (1).
class _HeroPieces extends MultiChildRenderObjectWidget {
  const _HeroPieces({
    required this.stack,
    required this.rowWidth,
    required this.stackWidth,
    required this.textDirection,
    required super.children,
  });

  final Animation<double> stack;
  final double rowWidth;
  final double stackWidth;
  final TextDirection textDirection;

  @override
  RenderObject createRenderObject(BuildContext context) =>
      _RenderHeroPieces(stack, rowWidth, stackWidth, textDirection);

  @override
  void updateRenderObject(BuildContext context, _RenderHeroPieces renderObject) => renderObject
    ..rowWidth = rowWidth
    ..stackWidth = stackWidth
    ..textDirection = textDirection;
}

class _HeroPiece extends ContainerBoxParentData<RenderBox> {}

class _RenderHeroPieces extends RenderBox
    with ContainerRenderObjectMixin<RenderBox, _HeroPiece>, RenderBoxContainerDefaultsMixin<RenderBox, _HeroPiece> {
  _RenderHeroPieces(this._stack, this._rowWidth, this._stackWidth, this._textDirection);

  final Animation<double> _stack;

  double _rowWidth;
  set rowWidth(double value) {
    if (value == _rowWidth) return;
    _rowWidth = value;
    markNeedsLayout();
  }

  double _stackWidth;
  set stackWidth(double value) {
    if (value == _stackWidth) return;
    _stackWidth = value;
    markNeedsLayout();
  }

  TextDirection _textDirection;
  set textDirection(TextDirection value) {
    if (value == _textDirection) return;
    _textDirection = value;
    markNeedsLayout();
  }

  @override
  void attach(PipelineOwner owner) {
    super.attach(owner);
    _stack.addListener(markNeedsLayout);
  }

  @override
  void detach() {
    _stack.removeListener(markNeedsLayout);
    super.detach();
  }

  @override
  void setupParentData(RenderBox child) {
    if (child.parentData is! _HeroPiece) child.parentData = _HeroPiece();
  }

  @override
  void performLayout() {
    final width = constraints.maxWidth;
    // Not past either form: the songs under the hero would rock with it.
    final t = _stack.value.clamp(0.0, 1.0);
    final [cover, lastPlay, keep, emblem, comment] = getChildrenAsList();
    cover.layout(const BoxConstraints(), parentUsesSize: true);
    emblem.layout(BoxConstraints(maxWidth: width), parentUsesSize: true);
    keep.layout(const BoxConstraints(), parentUsesSize: true);
    const keyGap = AlbumHeroTokens.keyGap;

    // The row form's own room beside the cover: the live width at rest, where it last rested while the list slides.
    const beside = DesktopShellTokens.albumCover + DesktopShellTokens.albumHeroRowGap;
    final rowRoom = math.min(
      DesktopShellTokens.albumBlocksMaxWidth,
      math.max(0.0, (t < 0.002 ? width : math.max(width, _rowWidth)) - beside),
    );
    final stackRoom = t > 0.998 ? width : math.min(width, _stackWidth);
    lastPlay.layout(
      BoxConstraints(
        maxWidth: math.max(0, _lerp(rowRoom - emblem.size.width - keyGap - keep.size.width, stackRoom, t)),
      ),
      parentUsesSize: true,
    );
    comment.layout(BoxConstraints(maxWidth: _lerp(rowRoom, stackRoom, t)), parentUsesSize: true);

    const gap = AlbumHeroTokens.blockGap;
    final top = math.max(lastPlay.size.height, emblem.size.height);
    final under = cover.size.height + DesktopShellTokens.albumHeroGap;
    final lastPlayRow = Offset(beside, (top - lastPlay.size.height) / 2);
    final emblemRow = Offset(beside + rowRoom - emblem.size.width, (top - emblem.size.height) / 2);
    final keepRow = Offset(emblemRow.dx - keyGap - keep.size.width, (top - keep.size.height) / 2);
    // The comment's gap above is its own.
    final commentRow = Offset(beside, top);
    final lastPlayStack = Offset(0, under);
    final emblemStack = Offset(0, under + lastPlay.size.height + gap);
    final keepStack = Offset(emblem.size.width + keyGap, emblemStack.dy + (emblem.size.height - keep.size.height) / 2);
    final commentStack = Offset(0, emblemStack.dy + emblem.size.height);
    void place(RenderBox child, Offset row, Offset stack) {
      final at = Offset(_lerp(row.dx, stack.dx, t), _lerp(row.dy, stack.dy, t));
      (child.parentData! as _HeroPiece).offset = _textDirection == TextDirection.ltr
          ? at
          : Offset(width - at.dx - child.size.width, at.dy);
    }

    place(cover, Offset.zero, Offset.zero);
    place(lastPlay, lastPlayRow, lastPlayStack);
    place(keep, keepRow, keepStack);
    place(emblem, emblemRow, emblemStack);
    place(comment, commentRow, commentStack);
    size = constraints.constrain(
      Size(
        width,
        _lerp(
          math.max(cover.size.height, commentRow.dy + comment.size.height),
          commentStack.dy + comment.size.height,
          t,
        ),
      ),
    );
  }

  @override
  void paint(PaintingContext context, Offset offset) => defaultPaint(context, offset);

  @override
  bool hitTestChildren(BoxHitTestResult result, {required Offset position}) =>
      defaultHitTestChildren(result, position: position);
}

/// The hero's sliver: while [stack] moves, the page scrolls by the height the hero gains or gives back.
class _HeldSongsSliver extends SingleChildRenderObjectWidget {
  const _HeldSongsSliver({required this.stack, required this.hold, required super.child});

  final Animation<double> stack;
  final bool hold;

  @override
  RenderObject createRenderObject(BuildContext context) => _RenderHeldSongs(stack, hold);

  @override
  void updateRenderObject(BuildContext context, _RenderHeldSongs renderObject) => renderObject.hold = hold;
}

class _RenderHeldSongs extends RenderSliverToBoxAdapter {
  _RenderHeldSongs(this._stack, this.hold);

  final Animation<double> _stack;

  /// Read at the next layout: a change alone moves nothing.
  bool hold;

  double? _lastHeight;
  double? _lastStack;

  @override
  void performLayout() {
    final child = this.child!;
    child.layout(constraints.asBoxConstraints(), parentUsesSize: true);
    final grown = child.size.height - (_lastHeight ?? child.size.height);
    final moved = _lastStack != null && _lastStack != _stack.value;
    _lastHeight = child.size.height;
    _lastStack = _stack.value;
    if (moved && (hold || constraints.scrollOffset > 0)) {
      final by = math.max(grown, -constraints.scrollOffset);
      if (by.abs() > precisionErrorTolerance) {
        geometry = SliverGeometry(scrollOffsetCorrection: by);
        return;
      }
    }
    super.performLayout();
  }
}
