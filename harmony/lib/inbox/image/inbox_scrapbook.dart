/// The Inbox as a scrapbook (YOI-97, owner's pick B; Android
/// ui/inbox/InboxScrapbook.kt): each day a loose collage under its header
/// (今天 · 3 样). A screenshot or photo is a piece of paper taped down,
/// leaning a little, with the songs found in it stuck on its corner like
/// stickers; a tap opens it. Songs, albums and the rest keep their rows (their
/// pull to add or archive, their opened lines) between the pieces. The way in
/// is the drop area on top: 什么都可以丢进来.
library;

import 'dart:async';
import 'dart:io';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../data/inbox/image/inbox_image_models.dart';
import '../../data/inbox/image/inbox_pictures.dart';
import '../../data/inbox/inbox_models.dart';
import '../../data/source/music_source.dart';
import '../../platform/openin/open_in_host.dart' show InboxPaste;
import '../../detail/playlist_row_presence.dart' show PresenceRow;
import '../../settings/sync/cloud_sync_texts.dart' show fixedSyncDate;
import '../../theme/tokens.dart';
import '../../ui/component/lane_presence.dart';
import '../../ui/component/media_artwork.dart';
import '../../ui/component/spring_placement.dart';
import '../inbox_menu.dart';
import '../inbox_pull.dart';
import '../inbox_strings.dart';
import '../inbox_texts.dart';
import 'inbox_image_page.dart';
import 'inbox_image_pictures.dart' show inboxDecodeWidth;
import 'inbox_image_state.dart';
import 'inbox_image_strings.dart';
import 'inbox_paste_slot.dart';

/// A day's entries under its header: [day] the local date, newest day first, the list's order kept within.
@immutable
final class InboxDay {
  const InboxDay(this.day, this.items);
  final DateTime day;
  final List<InboxItem> items;
}

/// [items] (newest first) grouped by the local day they were listed.
List<InboxDay> inboxDays(List<InboxItem> items) {
  final days = <DateTime, List<InboxItem>>{};
  for (final item in items) {
    final at = DateTime.fromMillisecondsSinceEpoch(item.entry.listedAt);
    (days[DateTime(at.year, at.month, at.day)] ??= []).add(item);
  }
  return [for (final MapEntry(:key, :value) in days.entries) InboxDay(key, value)];
}

/// 今天, 昨天, else the date short ("12月14日", "Dec 14"; with the year when it isn't this one).
String inboxDayLabel(InboxImageStrings s, DateTime day, DateTime now) {
  final today = DateTime(now.year, now.month, now.day);
  final days = today.difference(day).inHours / 24;
  if (days.round() == 0) return s.today;
  if (days.round() == 1) return s.yesterday;
  return fixedSyncDate(day, sameYear: day.year == now.year, chinese: s.zh);
}

/// How a piece leans and sits (Android `scrapLean`): a small tilt either way (±1.65°), how far it tucks under the
/// piece above (0, 5 or 10), and whether it is taped. The same piece always the same way, by its id's Java
/// `hashCode`, so a piece leans as it does on Android.
@immutable
final class ScrapLean {
  const ScrapLean(this.tiltDegrees, this.tuck, this.tape);
  final double tiltDegrees;
  final double tuck;
  final bool tape;

  factory ScrapLean.of(String id, {bool first = false}) {
    final hash = javaHash(id);
    final tilt = ((hash.abs() % 7) - 3) * 0.55;
    final tuck = first ? 0.0 : (((hash ~/ 7).abs() % 3) * 5).toDouble();
    final tape = (hash ~/ 31).abs() % 3 != 0;
    return ScrapLean(tilt, tuck, tape);
  }

  /// Java's / Kotlin's `String.hashCode` (UTF-16 units, 32-bit signed): stable across runs, as Dart's isn't.
  static int javaHash(String s) {
    var h = 0;
    for (final c in s.codeUnits) {
      h = (31 * h + c).toSigned(32);
    }
    return h;
  }
}

/// The scrapbook's lanes (Android's LazyVerticalStaggeredGrid): two on a phone, else as many as fit at least
/// [laneMin] wide; each piece goes into the lane that ends highest (the first such), so the lanes stay even. A
/// [fullLine] piece spans them all under the lowest, the lanes going on under it. Pieces fade in and out by their
/// keys, and travel to a new place under a [SpringPlacement].
class ScrapLanes extends StatefulWidget {
  const ScrapLanes({super.key, required this.children, this.fullLine = const {}});

  /// Each with its key.
  final List<Widget> children;

  /// The keys of the pieces across all the lanes.
  final Set<Key> fullLine;

  /// Android ScrapLaneMin.
  static const laneMin = 210.0;
  static const spacing = 4.0;

  /// Two lanes below 600 (a phone, Android's Compact), else Adaptive([laneMin]).
  static int lanesFor(double width) => width < 600 ? 2 : math.max(2, ((width + spacing) / (laneMin + spacing)).floor());

  @override
  State<ScrapLanes> createState() => _ScrapLanesState();
}

class _ScrapLanesState extends State<ScrapLanes> {
  late final _presence = LanePresenceBook(
    // A piece undone back into place starts at rest, not swiped off.
    freshOnReturn: true,
    onChanged: () {
      if (mounted) setState(() {});
    },
  );

  @override
  Widget build(BuildContext context) {
    final pieces = _presence.layOut([for (final child in widget.children) PresenceRow(child.key!, child)]);
    return LayoutBuilder(
      builder: (context, c) => _Masonry(
        lanes: ScrapLanes.lanesFor(c.maxWidth),
        spacing: ScrapLanes.spacing,
        rtl: Directionality.of(context) == TextDirection.rtl,
        children: [
          for (final p in pieces)
            _ScrapSpan(
              key: p.key,
              fullLine: !p.leaving && widget.fullLine.contains(p.rowKey),
              leaving: p.leaving,
              child: SpringPlaced(key: p.key, child: p.child),
            ),
        ],
      ),
    );
  }
}

/// How a piece sits in the lanes: across them all, or on its way out where it was.
class _ScrapSpan extends ParentDataWidget<_MasonryData> {
  const _ScrapSpan({super.key, required this.fullLine, required this.leaving, required super.child});

  final bool fullLine;
  final bool leaving;

  @override
  void applyParentData(RenderObject renderObject) {
    final data = renderObject.parentData! as _MasonryData;
    if (data.fullLine == fullLine && data.leaving == leaving) return;
    data
      ..fullLine = fullLine
      ..leaving = leaving;
    renderObject.parent?.markNeedsLayout();
  }

  @override
  Type get debugTypicalAncestorWidgetClass => _Masonry;
}

class _Masonry extends MultiChildRenderObjectWidget {
  const _Masonry({required this.lanes, required this.spacing, required this.rtl, required super.children});

  final int lanes;
  final double spacing;
  final bool rtl;

  @override
  RenderObject createRenderObject(BuildContext context) => _RenderMasonry(lanes, spacing, rtl);

  @override
  void updateRenderObject(BuildContext context, _RenderMasonry renderObject) {
    renderObject
      ..lanes = lanes
      ..spacing = spacing
      ..rtl = rtl;
  }
}

class _MasonryData extends ContainerBoxParentData<RenderBox> {
  bool fullLine = false;
  bool leaving = false;
}

class _RenderMasonry extends RenderBox
    with ContainerRenderObjectMixin<RenderBox, _MasonryData>, RenderBoxContainerDefaultsMixin<RenderBox, _MasonryData> {
  _RenderMasonry(this._lanes, this._spacing, this._rtl);

  bool _rtl;
  set rtl(bool value) {
    if (value == _rtl) return;
    _rtl = value;
    markNeedsLayout();
  }

  int _lanes;
  set lanes(int value) {
    if (value == _lanes) return;
    _lanes = value;
    markNeedsLayout();
  }

  double _spacing;
  set spacing(double value) {
    if (value == _spacing) return;
    _spacing = value;
    markNeedsLayout();
  }

  @override
  void setupParentData(RenderBox child) {
    if (child.parentData is! _MasonryData) child.parentData = _MasonryData();
  }

  @override
  void performLayout() {
    final width = constraints.maxWidth;
    final laneWidth = math.max(0.0, (width - _spacing * (_lanes - 1)) / _lanes);
    final ends = List<double>.filled(_lanes, 0);
    var child = firstChild;
    while (child != null) {
      final data = child.parentData! as _MasonryData;
      if (data.leaving && child.hasSize) {
        // Where and as wide as it was, taking no room.
        child.layout(child.constraints, parentUsesSize: true);
        child = data.nextSibling;
        continue;
      }
      if (data.fullLine) {
        final y = ends.reduce(math.max);
        child.layout(BoxConstraints.tightFor(width: width), parentUsesSize: true);
        data.offset = Offset(0, y);
        ends.fillRange(0, _lanes, y + child.size.height);
        child = data.nextSibling;
        continue;
      }
      var lane = 0;
      for (var i = 1; i < _lanes; i++) {
        if (ends[i] < ends[lane]) lane = i;
      }
      child.layout(BoxConstraints.tightFor(width: laneWidth), parentUsesSize: true);
      final x = lane * (laneWidth + _spacing);
      data.offset = Offset(_rtl ? width - x - laneWidth : x, ends[lane]);
      ends[lane] += child.size.height;
      child = data.nextSibling;
    }
    size = constraints.constrain(Size(width, ends.fold(0.0, math.max)));
  }

  @override
  bool hitTestChildren(BoxHitTestResult result, {required Offset position}) =>
      defaultHitTestChildren(result, position: position);

  @override
  void paint(PaintingContext context, Offset offset) => defaultPaint(context, offset);
}

/// 什么都可以丢进来: the drop area on top of the Inbox, in place of the "+". 粘贴 the system Paste button where there
/// is one (a picture kept, else the text into the sheet), else the sheet's paste;
/// 选图片 the photo picker, 更多方式 the whole sheet (scan, search, a link typed in).
class InboxDropArea extends StatelessWidget {
  const InboxDropArea({
    super.key,
    required this.onPaste,
    required this.onPick,
    required this.onMore,
    this.onListen,
    this.onPasted,
  });

  /// 粘贴 tapped in Flutter (no system Paste button over it): the add sheet.
  final VoidCallback onPaste;

  /// What the system Paste button over 粘贴 read (HarmonyOS; [InboxPasteSlot]).
  final ValueChanged<InboxPaste>? onPasted;
  final VoidCallback? onPick;
  final VoidCallback? onListen;
  final VoidCallback onMore;

  @override
  Widget build(BuildContext context) {
    final s = InboxImageStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    return CustomPaint(
      painter: _DashedOutline(color: colors.outline.withValues(alpha: 0.7)),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 18, vertical: 16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(s.dropTitle, style: text.titleMedium),
            const SizedBox(height: 2),
            Text(s.dropBody, style: text.bodySmall?.copyWith(color: colors.onSurfaceVariant)),
            const SizedBox(height: 12),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                if (onPasted case final onPasted?)
                  InboxPasteSlot(
                    onPasted: onPasted,
                    child: _DropPill(icon: YoinSymbols.copy, label: s.dropPaste, primary: true, onTap: onPaste),
                  )
                else
                  _DropPill(icon: YoinSymbols.copy, label: s.dropPaste, primary: true, onTap: onPaste),
                if (onPick != null) _DropPill(icon: YoinSymbols.image, label: s.dropPick, onTap: onPick!),
                if (onListen != null) _DropPill(icon: YoinSymbols.mic, label: s.dropListen, onTap: onListen!),
                _DropPill(
                  key: const ValueKey('inbox-drop-more'),
                  icon: YoinSymbols.add,
                  label: s.dropMore,
                  onTap: onMore,
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

/// The pill is laid out by [InboxDropTokens] alone (no gap that shrinks with the text, as [FilledButton.icon]'s
/// does): the platform's Paste button takes the same measures ([inboxDropPillLook]).
class _DropPill extends StatelessWidget {
  const _DropPill({super.key, required this.icon, required this.label, required this.onTap, this.primary = false});

  final IconData icon;
  final String label;
  final VoidCallback onTap;
  final bool primary;

  @override
  Widget build(BuildContext context) {
    final style = FilledButton.styleFrom(
      minimumSize: const Size(0, InboxDropTokens.pillHeight),
      padding: const EdgeInsets.symmetric(horizontal: InboxDropTokens.pillPadding),
    );
    final child = Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Icon(icon, size: InboxDropTokens.pillIcon),
        const SizedBox(width: InboxDropTokens.pillGap),
        Flexible(child: Text(label, maxLines: 1)),
      ],
    );
    return primary
        ? FilledButton(onPressed: onTap, style: style, child: child)
        : FilledButton.tonal(onPressed: onTap, style: style, child: child);
  }
}

class _DashedOutline extends CustomPainter {
  _DashedOutline({required this.color});
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()
      ..color = color
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.5;
    final path = Path()..addRRect(RRect.fromRectAndRadius(Offset.zero & size, const Radius.circular(24)));
    for (final metric in path.computeMetrics()) {
      var d = 0.0;
      while (d < metric.length) {
        canvas.drawPath(metric.extractPath(d, math.min(d + 8, metric.length)), paint);
        d += 14;
      }
    }
  }

  @override
  bool shouldRepaint(_DashedOutline old) => old.color != color;
}

/// A day's header: 今天 and how many things came in that day.
class InboxDayHeader extends StatelessWidget {
  const InboxDayHeader({super.key, required this.label, required this.count});

  final String label;
  final int count;

  @override
  Widget build(BuildContext context) {
    final s = InboxImageStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(20, 20, 16, 6),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          Text(label, style: text.headlineSmall),
          const SizedBox(width: 10),
          Padding(
            padding: const EdgeInsets.only(bottom: 3),
            child: Text(s.dayCount(count), style: text.labelLarge?.copyWith(color: colors.onSurfaceVariant)),
          ),
        ],
      ),
    );
  }
}

/// A found song's sticker on a piece.
@immutable
final class InboxSticker {
  const InboxSticker(this.title, this.coverUrl);
  final String title;
  final String? coverUrl;
}

/// A screenshot or photo, taped down: the picture (a long screenshot shows its top), its found songs stuck on the
/// corner (two, then "+n"), and a quiet caption (where it's from, and how reading it went). A tap opens it; a pull
/// toward the end archives it, as a row's does; one toward the start, or 核对歌曲 in its menu, opens its songs to check
/// (YOI-226): nothing of a picture goes into the Library from the wall. Several pictures are a small pile: the next ones
/// lie under the first, each turned a little further, and the songs of all of them stick on it.
class InboxImagePiece extends StatefulWidget {
  const InboxImagePiece({
    super.key,
    required this.entry,
    required this.pictures,
    required this.nowMs,
    required this.activeProfileId,
    required this.source,
    required this.onOpen,
    required this.onArchive,
    this.first = false,
  });

  final InboxEntry entry;

  /// At least one is shown ([InboxPictures.shown]).
  final InboxPictures pictures;

  /// One of its day's first two pieces: it sits under the header, tucked under nothing.
  final bool first;
  final int nowMs;
  final String? activeProfileId;
  final MusicSource? source;
  final VoidCallback onOpen;
  final Future<bool> Function() Function() onArchive;

  static const _maxStickers = 2;

  /// How many of an entry's other pictures lie behind the first: enough to say there are several.
  static const _behind = 2;

  @override
  State<InboxImagePiece> createState() => _InboxImagePieceState();
}

class _InboxImagePieceState extends State<InboxImagePiece> {
  final _pull = GlobalKey<InboxPullState>();

  @override
  Widget build(BuildContext context) {
    final InboxImagePiece(:entry, :pictures, :first, :nowMs, :activeProfileId, :source, :onOpen, :onArchive) = widget;
    final s = InboxImageStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final lean = ScrapLean.of(entry.id, first: first);
    final image = pictures.shown.first;
    final songs = [for (final x in pictures.songs) x.song];
    // The wall waits for all of them: more may be found.
    final each = [for (final x in pictures.shown) readingOf(x)];
    final reading = each.where((r) => r.working).firstOrNull ?? readingTogether(each, songs: songs.isNotEmpty);
    final stickers = [
      for (final x in songs)
        if (x.isFound)
          InboxSticker(
            x.title ?? x.candidateTitle,
            inboxImageCoverUrl(x.coverKey, x.profileId, activeProfileId, source, size: 128),
          ),
    ];
    final reviewCount = songs.where((x) => x.state == ImageSong.review).length;
    final polaroid = reading == InboxImageReading.noText || !image.screenshot;
    final aspect = image.width <= 0 || image.height <= 0 ? 1.0 : (image.height / image.width).clamp(0.6, 1.35);
    final paper = colors.brightness == Brightness.dark ? colors.surfaceContainerHigh : colors.surfaceContainerLowest;
    final name = pictures.shown.length > 1 ? s.pictures(pictures.shown.length) : inboxImageName(s, image);
    final state = _stateLine(s, reading, stickers.length, reviewCount);
    final strings = InboxStrings.of(context);
    void menu() => unawaited(
      showInboxMenu(
        context,
        title: name,
        subtitle: state,
        cover: ClipRRect(
          borderRadius: BorderRadius.circular(ShapeTokens.thumb),
          child: Image.file(
            File(image.filePath),
            fit: BoxFit.cover,
            alignment: Alignment.topCenter,
            cacheWidth: inboxDecodeWidth(SheetTokens.trackMenuCover * MediaQuery.devicePixelRatioOf(context)),
            errorBuilder: (_, _, _) => Icon(YoinSymbols.image, color: colors.onSurfaceVariant),
          ),
        ),
        groups: [
          [
            InboxMenuAction(label: strings.playlistCheck, icon: YoinSymbols.playlist, onTap: onOpen),
            InboxMenuAction(
              label: strings.archive,
              icon: YoinSymbols.folder,
              onTap: () => _pull.currentState?.archive(),
            ),
          ],
        ],
      ),
    );
    final piece = Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(6, 12, 10, 8),
      child: Transform.rotate(
        angle: lean.tiltDegrees * math.pi / 180,
        child: Stack(
          clipBehavior: Clip.none,
          children: [
            for (final (i, under) in pictures.shown.skip(1).take(InboxImagePiece._behind).indexed.toList().reversed)
              Positioned.fill(
                key: ValueKey('inbox-print-under-${under.id}'),
                child: _Under(under, index: i, paper: paper),
              ),
            Semantics(
              button: true,
              label: '${s.open}: $name',
              child: GestureDetector(
                onTap: onOpen,
                onLongPress: menu,
                onSecondaryTap: menu,
                child: Container(
                  decoration: BoxDecoration(
                    color: paper,
                    borderRadius: BorderRadius.circular(4),
                    border: Border.all(color: colors.outlineVariant.withValues(alpha: 0.6), width: 0.5),
                  ),
                  padding: EdgeInsets.fromLTRB(7, 7, 7, polaroid ? 14 : 8),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      AspectRatio(
                        aspectRatio: 1 / aspect,
                        child: ClipRRect(
                          borderRadius: BorderRadius.circular(2),
                          child: ColoredBox(
                            color: colors.surfaceContainerHigh,
                            child: LayoutBuilder(
                              builder: (context, c) => Image.file(
                                File(image.filePath),
                                fit: BoxFit.cover,
                                alignment: Alignment.topCenter,
                                cacheWidth: inboxDecodeWidth(c.maxWidth * MediaQuery.devicePixelRatioOf(context)),
                                gaplessPlayback: true,
                                errorBuilder: (_, _, _) => Icon(YoinSymbols.image, color: colors.onSurfaceVariant),
                              ),
                            ),
                          ),
                        ),
                      ),
                      SizedBox(height: polaroid ? 10 : 7),
                      _Caption(
                        image: image,
                        name: name,
                        age: inboxAge(InboxStrings.of(context), entry.listedAt, nowMs),
                        state: state,
                        found: reading == InboxImageReading.done && (stickers.isNotEmpty || reviewCount > 0),
                      ),
                    ],
                  ),
                ),
              ),
            ),
            if (lean.tape)
              PositionedDirectional(
                top: -10,
                start: 0,
                end: 0,
                child: Center(child: _Tape(seed: entry.id)),
              ),
            if (stickers.isNotEmpty)
              PositionedDirectional(
                top: -8,
                end: -8,
                child: _Stickers(stickers: stickers, paper: paper),
              ),
          ],
        ),
      ),
    );
    return InboxPull(
      key: _pull,
      archiveLabel: strings.archive,
      onArchive: onArchive,
      start: InboxPullStart.check(label: strings.playlistCheck, check: onOpen),
      backdrop: false,
      child: Transform.translate(offset: Offset(0, -lean.tuck), child: piece),
    );
  }

  static String _stateLine(InboxImageStrings s, InboxImageReading reading, int found, int review) =>
      switch (reading) {
        InboxImageReading.reading => s.reading,
        InboxImageReading.looking => s.looking,
        InboxImageReading.unreached => s.unlooked,
        InboxImageReading.noText => s.noText,
        InboxImageReading.notRead => s.notRead,
        InboxImageReading.done when found > 0 => s.found(found),
        InboxImageReading.done when review > 0 => s.reviewCount(review),
        InboxImageReading.done => s.noSong,
      };
}

/// One of the next pictures, its edges out from under the first: a little deeper in the dark, as paper on paper is one sheet.
class _Under extends StatelessWidget {
  const _Under(this.picture, {required this.index, required this.paper});

  final InboxImage picture;
  final int index;
  final Color paper;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return ExcludeSemantics(
      child: IgnorePointer(
        child: Transform.rotate(
          angle: (index.isEven ? 3 : -2.7) * math.pi / 180,
          child: Container(
            decoration: BoxDecoration(
              color: paper,
              borderRadius: BorderRadius.circular(4),
              border: Border.all(color: colors.outlineVariant.withValues(alpha: 0.6), width: 0.5),
            ),
            foregroundDecoration: BoxDecoration(
              color: colors.shadow.withValues(alpha: 0.1 * (index + 1)),
              borderRadius: BorderRadius.circular(4),
            ),
            padding: const EdgeInsets.all(7),
            child: LayoutBuilder(
              builder: (context, c) => Image.file(
                File(picture.filePath),
                fit: BoxFit.cover,
                alignment: Alignment.topCenter,
                cacheWidth: inboxDecodeWidth(c.maxWidth * MediaQuery.devicePixelRatioOf(context)),
                gaplessPlayback: true,
                errorBuilder: (_, _, _) => const SizedBox.shrink(),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _Caption extends StatelessWidget {
  const _Caption({
    required this.image,
    required this.name,
    required this.age,
    required this.state,
    required this.found,
  });

  final InboxImage image;
  final String name;
  final String age;
  final String state;
  final bool found;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final quiet = colors.onSurfaceVariant.withValues(alpha: 0.75);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 2),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Icon(
                image.screenshot ? YoinSymbols.smartphone : YoinSymbols.image,
                size: 14,
                color: colors.onSurfaceVariant,
              ),
              const SizedBox(width: 6),
              Flexible(
                child: Text(
                  name,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: text.labelMedium?.copyWith(color: colors.onSurfaceVariant),
                ),
              ),
              const SizedBox(width: 6),
              Text(age, maxLines: 1, style: text.labelSmall?.copyWith(color: quiet)),
            ],
          ),
          Padding(
            padding: const EdgeInsets.only(top: 2),
            child: Text(
              state,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: text.labelSmall?.copyWith(color: found ? colors.primary : quiet),
            ),
          ),
        ],
      ),
    );
  }
}

/// A strip of tape across a piece's top edge, in one of the scheme's soft containers.
class _Tape extends StatelessWidget {
  const _Tape({required this.seed});
  final String seed;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final tapes = [colors.tertiaryContainer, colors.primaryContainer, colors.secondaryContainer];
    final h = seed.codeUnits.fold<int>(0, (a, c) => (a * 31 + c) & 0x7fffffff);
    return Transform.rotate(
      angle: (h.isEven ? -4 : 3) * math.pi / 180,
      child: Container(
        width: 56,
        height: 18,
        decoration: BoxDecoration(
          color: tapes[h % tapes.length].withValues(alpha: 0.82),
          borderRadius: BorderRadius.circular(2),
        ),
      ),
    );
  }
}

/// The found songs' covers, stuck on the picture's corner: two at most, then "+n".
class _Stickers extends StatelessWidget {
  const _Stickers({required this.stickers, required this.paper});

  final List<InboxSticker> stickers;
  final Color paper;

  @override
  Widget build(BuildContext context) {
    final s = InboxImageStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final shown = stickers.take(InboxImagePiece._maxStickers).toList();
    final more = stickers.length - shown.length;
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        for (var i = 0; i < shown.length; i++)
          Transform.translate(
            offset: Offset(i == 0 ? 0 : -14.0 * i, 0),
            child: Transform.rotate(
              angle: (i.isEven ? 6 : -5) * math.pi / 180,
              child: Tooltip(
                message: shown[i].title,
                child: Container(
                  width: 44,
                  height: 44,
                  padding: const EdgeInsets.all(2),
                  decoration: BoxDecoration(
                    shape: BoxShape.circle,
                    border: Border.all(color: paper, width: 2),
                  ),
                  child: MediaArtwork(
                    url: shown[i].coverUrl,
                    fallbackIcon: YoinSymbols.musicNote,
                    radius: 20,
                    circle: true,
                  ),
                ),
              ),
            ),
          ),
        if (more > 0)
          Transform.translate(
            offset: Offset(-14.0 * shown.length + 8, 0),
            child: Container(
              width: 28,
              height: 28,
              alignment: Alignment.center,
              decoration: BoxDecoration(color: colors.primary, shape: BoxShape.circle),
              child: Text(
                s.moreSongs(more),
                style: Theme.of(context).textTheme.labelSmall?.copyWith(color: colors.onPrimary),
              ),
            ),
          ),
      ],
    );
  }
}
