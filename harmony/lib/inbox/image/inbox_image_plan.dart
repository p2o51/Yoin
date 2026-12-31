/// Where the parts of an opened Inbox picture's page lie (YOI-226; Android
/// ui/inbox/image/InboxImagePlan.kt): the picture, its keys under it, the
/// songs, the bar. Side by side on a wide window, over each other on a tall
/// one, on the two halves of one half folded. All in logical pixels, pure.
library;

import 'dart:math' as math;

import 'package:flutter/foundation.dart';

const double imageBarHeight = 64;
const double _barFoot = 8;

const double _air = 16;

/// Between the picture and its keys; where the dots stand between them, too.
const double _toolsAir = 12;
const double _dotsAir = 24;

/// Between the texts and links and the list.
const double _copiedAir = 8;

/// The round buttons' row over the picture.
const double _head = 64;
const double _columnGap = 32;

/// A portrait's list and picture are no wider than this; a landscape's column.
const double _portraitMost = 640;
const double _columnMost = 560;

/// The picture keeps this much of the height, however many songs there are; less where the type is large.
const double _pictureLeast = 240;
const double _pictureLeastLarge = 140;
const double _largeRow = 80;

/// Its keys are no narrower than this, however slim the picture.
const double _toolsLeast = 400;

/// A long screenshot is no narrower than this where it could be shown whole: it scrolls instead.
const double _narrowLeast = 280;

/// One too long for that, its words to be picked: it scrolls anyway, so it is as wide as the phone it was taken on.
const double _longWidth = 412;

/// 完成 beside the keys, in one line under the picture.
const double _doneWidth = 224;
const double _lineMost = 720;

/// The window as the page has it: what the system's bars and the keyboard
/// ([bottom]) take off each side, the fold lying across it.
@immutable
final class ImageSpace {
  const ImageSpace(
    this.width,
    this.height, {
    this.top = 0,
    this.bottom = 0,
    this.left = 0,
    this.right = 0,
    this.low = false,
    this.hinge,
  });

  final double width;
  final double height;
  final double top;
  final double bottom;
  final double left;
  final double right;

  /// Shorter than a tablet's: a phone on its side.
  final bool low;

  /// A half-folded screen's hinge, from top to bottom; null where there is none.
  final (double, double)? hinge;

  bool get wide => width >= 600;

  /// Picture and list side by side.
  bool get sideBySide => hinge == null && (low && width > height || width >= 840 && width > height);

  /// The page's side margin.
  double get edge => wide ? 24 : 16;

  double get _inner => width - left - right;
  double get _barTop => height - bottom - imageBarHeight - _barFoot;

  /// Where the list has to end.
  double _foot(bool bar) => bar ? _barTop - _air : height - bottom - _barFoot;
}

/// A picture seen through a window [height] tall; whole it is [imageHeight].
@immutable
final class PictureFrame {
  const PictureFrame(this.width, this.height, this.imageHeight);

  final double width;
  final double height;
  final double imageHeight;

  bool get cropped => height < imageHeight - 1;
}

/// How wide a picture is shown: [most], or ([whole]) as wide as it is seen whole, a longer one [long] and scrolled.
@immutable
final class PictureFit {
  const PictureFit(this.most, {required this.whole, required this.long});

  final double most;
  final bool whole;
  final double long;

  double width(double ratio, double room) => whole ? _fitted(most, room, ratio, long) : most;

  /// The widest of the pictures in [room].
  double _widest(List<double> ratios, double room) => ratios.map((r) => width(r, room)).reduce(math.max);
}

/// [placeImage]'s answer. The pictures stand side by side in one place, round
/// [middle], from [pictureTop] and [pictureHeight] high: what the tallest
/// ([ratio]) needs, so nothing moves as one goes on to the next; each has its [frame] in the middle of it.
@immutable
final class ImagePlan {
  const ImagePlan({
    required this.middle,
    required this.pictureTop,
    required this.pictureHeight,
    required this.fit,
    required this.ratio,
    required this.toolsLeft,
    required this.toolsTop,
    required this.toolsWidth,
    required this.toolsHeight,
    required this.columnLeft,
    required this.columnWidth,
    required this.copiedTop,
    required this.copiedHeight,
    required this.rowsTop,
    required this.rowsHeight,
    required this.barTop,
    required this.step,
    required this.dotsY,
    this.big,
    this.folds = false,
  });

  final double middle;
  final double pictureTop;
  final double pictureHeight;
  final PictureFit fit;
  final double ratio;
  final double toolsLeft;
  final double toolsTop;
  final double toolsWidth;
  final double toolsHeight;
  final double columnLeft;
  final double columnWidth;

  /// The texts and links stand at the head of the list's column.
  final double copiedTop;
  final double copiedHeight;
  final double rowsTop;
  final double rowsHeight;
  final double barTop;

  /// From one picture to the next.
  final double step;

  /// The dots' middle; they stand under the pictures.
  final double dotsY;

  /// Null where a picture never gets more room; else whether it has it all now.
  final bool? big;

  /// The list has made room for the pictures: a song sent to it goes into the bar's key.
  final bool folds;

  PictureFrame frame(double ratio) {
    final r = _sane(ratio);
    final width = fit.width(r, pictureHeight);
    return PictureFrame(width, math.min(width * r, pictureHeight), width * r);
  }

  /// A tap on the picture gives it all the room, or takes it back.
  bool growsFor(double ratio) => big != null && (big! || frame(ratio).cropped);

  PictureFrame get _lead => frame(ratio);

  /// The tallest picture's.
  double get pictureWidth => _lead.width;
  double get pictureLeft => middle - _lead.width / 2;
  double get imageHeight => _lead.imageHeight;
  bool get grows => growsFor(ratio);
}

double _sane(double ratio) => ratio.isFinite && ratio > 0 ? ratio : 1;

/// What the page has to show: [rows] of [rowHeight] with [extra] (the prints)
/// under them, its keys [tools] high (0: none), the texts and links over it
/// [copied] high (0: none), and whether there is a [bar]. [big]: the picture
/// has all the room the list would take; [words]: so it has while its words
/// are chosen, and it is whole. [dots]: there are several pictures.
@immutable
final class ImageWants {
  const ImageWants(
    this.rows,
    this.rowHeight, {
    this.extra = 0,
    this.tools = 56,
    this.bar = true,
    this.big = false,
    this.words = false,
    this.dots = false,
    this.copied = 0,
  });

  final int rows;
  final double rowHeight;
  final double extra;
  final double tools;
  final bool bar;
  final bool big;
  final bool words;
  final bool dots;
  final double copied;

  double get _overList => copied > 0 ? copied + _copiedAir : 0;
  double get _list => rows * rowHeight + extra;
  double get _airOver => dots ? _dotsAir : _toolsAir;
  double get _underPicture => tools > 0
      ? _airOver + tools
      : dots
      ? _dotsAir
      : 0;
  double get _least => rowHeight > _largeRow ? _pictureLeastLarge : _pictureLeast;

  PictureFit _fit(double most, {bool whole = true}) =>
      PictureFit(most, whole: whole || words, long: words ? _longWidth : _narrowLeast);
}

/// [ratios]: the pictures' heights over their widths.
ImagePlan placeImage(ImageSpace space, List<double> ratios, ImageWants wants) {
  final each = ratios.isEmpty ? const [1.0] : ratios.map(_sane).toList();
  if (space.sideBySide) return _beside(space, each, wants);
  final hinge = space.hinge;
  return hinge != null ? _folded(space, each, wants, hinge) : _under(space, each, wants);
}

double _room(double value) => math.max(0, value);

/// [value] no more than [most], whatever [least] says.
double _between(double least, double value, double most) => math.min(math.max(least, value), most);

ImagePlan _under(ImageSpace space, List<double> ratios, ImageWants wants) {
  final edge = space.edge;
  final top = space.top + _head;
  final copied = wants.copied > 0
      ? _air + wants.copied - (wants._list > 0 && !wants.big && !wants.words ? _air - _copiedAir : 0)
      : 0.0;
  final most = _room(space._foot(wants.bar) - top - wants._underPicture - copied);
  final inner = space._inner - 2 * edge;
  final width = math.min(_portraitMost, inner);
  final tallest = ratios.reduce(math.max);
  final listMost = most - _air - math.min(width * tallest, wants._least);
  final listHeight = wants.big || wants.words ? 0.0 : math.min(_fitList(wants, listMost), most);
  final room = _room(most - (listHeight > 0 ? listHeight + _air : 0));
  final fit = wants._fit(width, whole: space.wide);
  // While words are chosen the keys stay right over 完成, whatever picture is above them.
  final height = wants.words ? room : math.min(fit.width(tallest, room) * tallest, room);
  final middle = space.left + edge + inner / 2;
  // With 完成 alone under them the keys are as wide as it.
  final tools = space.wide && !wants.words ? _between(_toolsLeast, fit._widest(ratios, height), width) : width;
  return ImagePlan(
    middle: middle,
    pictureTop: top,
    pictureHeight: height,
    fit: fit,
    ratio: tallest,
    toolsLeft: middle - tools / 2,
    toolsTop: top + height + wants._airOver,
    toolsWidth: tools,
    toolsHeight: wants.tools,
    columnLeft: middle - width / 2,
    columnWidth: width,
    copiedTop: top + height + wants._underPicture + _air,
    copiedHeight: wants.copied,
    // Folded away, it goes down into the bar.
    rowsTop: wants.words ? space._barTop - _air : top + height + wants._underPicture + _air + wants._overList,
    rowsHeight: listHeight,
    barTop: space._barTop,
    step: tools + edge,
    dotsY: top + height + _dotsAir / 2,
    big: wants.big,
    folds: wants.words,
  );
}

/// Side by side: the picture over its keys, which stand on the bar's line; the list and the bar have the column beside them.
ImagePlan _beside(ImageSpace space, List<double> ratios, ImageWants wants) {
  // On a low window the round buttons stand beside the picture and the column, not over them.
  final edge = space.edge + (space.low ? _head : 0);
  final top = space.top + (space.low ? _barFoot : _head);
  final tall = _room(space.height - space.bottom - _barFoot - top - wants._underPicture);
  final inner = space._inner - 2 * edge;
  final fit = wants._fit(_between(_narrowLeast, inner - _columnGap - _columnMost + 80, inner * .6));
  final tallest = ratios.reduce(math.max);
  if (wants.words) {
    final alone = wants._fit(inner);
    // The list stays only if the pictures are no smaller for it.
    if (ratios.any((r) => fit.width(r, tall) < alone.width(r, tall) - 1)) {
      return _overLine(space, edge, top, inner, alone, ratios, wants);
    }
  }
  final height = math.min(fit.width(tallest, tall) * tallest, tall);
  final tools = math.max(fit._widest(ratios, height), math.min(_toolsLeast, inner * .5));
  final column = math.min(_columnMost, inner - _columnGap - tools);
  final left = space.left + edge + (inner - tools - _columnGap - column) / 2;
  final rowsTop = top + wants._overList;
  final most = _room(space._foot(wants.bar) - rowsTop);
  return ImagePlan(
    middle: left + tools / 2,
    pictureTop: top,
    pictureHeight: height,
    fit: fit,
    ratio: tallest,
    toolsLeft: left,
    toolsTop: top + height + wants._airOver,
    toolsWidth: tools,
    toolsHeight: wants.tools,
    columnLeft: left + tools + _columnGap,
    columnWidth: column,
    copiedTop: top,
    copiedHeight: wants.copied,
    rowsTop: rowsTop,
    rowsHeight: math.min(_fitList(wants, most), most),
    barTop: space._barTop,
    step: tools + _columnGap,
    dotsY: top + height + _dotsAir / 2,
  );
}

/// The pictures alone, words being chosen, on a window wider than it is tall: under them one line, the keys and 完成.
ImagePlan _overLine(
  ImageSpace space,
  double edge,
  double top,
  double inner,
  PictureFit fit,
  List<double> ratios,
  ImageWants wants,
) {
  final bar = space._barTop;
  final foot = math.min(bar, bar + imageBarHeight - wants.tools);
  final height = _room(foot - wants._airOver - top);
  final line = _between(_toolsLeast + _air + _doneWidth, math.min(fit._widest(ratios, height), _lineMost), inner);
  final done = math.min(_doneWidth, line * .4);
  final middle = space.left + edge + inner / 2;
  return ImagePlan(
    middle: middle,
    pictureTop: top,
    pictureHeight: height,
    fit: fit,
    ratio: ratios.reduce(math.max),
    toolsLeft: middle - line / 2,
    toolsTop: math.min(bar + (imageBarHeight - wants.tools) / 2, bar + imageBarHeight - wants.tools),
    toolsWidth: line - _air - done,
    toolsHeight: wants.tools,
    columnLeft: middle + line / 2 - done,
    columnWidth: done,
    copiedTop: top,
    copiedHeight: 0,
    rowsTop: bar - _air,
    rowsHeight: 0,
    barTop: bar,
    step: math.max(line, fit._widest(ratios, height)) + _columnGap,
    dotsY: top + height + _dotsAir / 2,
    folds: true,
  );
}

/// Half folded, standing on its lower half: the picture on the upper one, what is touched on the lower.
ImagePlan _folded(ImageSpace space, List<double> ratios, ImageWants wants, (double, double) hinge) {
  final edge = space.edge;
  final top = space.top + _head;
  final inner = space._inner - 2 * edge;
  final width = math.min(_portraitMost, inner);
  final room = _room(hinge.$1 - _air - top);
  final fit = wants._fit(width);
  final tallest = ratios.reduce(math.max);
  final toolsTop = hinge.$2 + _air;
  final copiedTop = toolsTop + (wants.tools > 0 ? wants.tools + _air : 0);
  final rowsTop = copiedTop + wants._overList;
  final most = _room(space._foot(wants.bar) - rowsTop);
  final middle = space.left + edge + inner / 2;
  final height = math.min(fit.width(tallest, room) * tallest, room);
  return ImagePlan(
    middle: middle,
    pictureTop: top,
    pictureHeight: height,
    fit: fit,
    ratio: tallest,
    toolsLeft: middle - width / 2,
    toolsTop: toolsTop,
    toolsWidth: width,
    toolsHeight: wants.tools,
    columnLeft: middle - width / 2,
    columnWidth: width,
    copiedTop: copiedTop,
    copiedHeight: wants.copied,
    rowsTop: rowsTop,
    rowsHeight: math.min(_fitList(wants, most), most),
    barTop: space._barTop,
    step: width + edge,
    dotsY: top + height + _air / 2,
  );
}

/// How wide a picture is seen whole in [room], up to [most]; a long one stays readable and scrolls.
double _fitted(double most, double room, double ratio, double long) {
  final whole = math.min(most, room / ratio);
  // A hair's breadth less is rounding.
  return whole >= math.min(most, _narrowLeast) - .5 ? whole : math.min(most, long);
}

/// All of the list where there is [most] for it. Else as much as there is,
/// ending in the middle of a row, so it shows there is more (a print cut anywhere shows it by itself).
double _fitList(ImageWants wants, double most) {
  final want = wants._list;
  final row = wants.rowHeight;
  if (want <= 0) return 0;
  if (want <= most) return want;
  if (most >= wants.rows * row) return most;
  return math.max(((most / row - .5).floorToDouble() + .5) * row, row);
}

const double _lineAir = 34;

/// How far a picture (≤ 0) is moved up in its window so that the lines at
/// [ys] (their middles) are seen; null: [now], within bounds. [zoom]: it is shown that much larger.
double panFor(PictureFrame frame, List<double>? ys, double now, {double zoom = 1}) {
  final least = math.min(0.0, frame.height - frame.imageHeight * zoom);
  if (ys == null || ys.isEmpty || zoom != 1) return now.clamp(least, 0);
  final from = ys.reduce(math.min) - _lineAir;
  final to = ys.reduce(math.max) + _lineAir;
  final at = to - from > frame.height ? -from : frame.height / 2 - (from + to) / 2;
  return at.clamp(least, 0);
}
