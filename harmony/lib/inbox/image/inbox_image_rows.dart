/// The list of an opened Inbox picture's page (YOI-226; Android
/// InboxImageRows.kt): its songs, what a song may be, or the playlists. Each
/// row comes, goes and moves by itself; what is sent to the list falls into it from the keys.
library;

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/semantics.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../nowplaying/haptics.dart';
import '../../ui/component/media_artwork.dart';
import 'inbox_image_live.dart';
import 'inbox_image_model.dart';
import 'inbox_image_parts.dart';
import 'inbox_image_state.dart';

const double _rise = 20;

/// Rows this far out of sight are only their place: an account may have hundreds of playlists.
const int _beyond = 3;
const double _firstRow = .07;
const double _nextRows = .04;
const double _nextRow = .034;

/// So many of a text's songs fall; no screen shows more.
const int _fallMost = 12;

/// Degrees a second, a record's own.
const double _turnSpeed = 80;

/// A row: a cover and its two lines, higher where the type is larger.
double imageRowHeight(BuildContext context) {
  final type = Theme.of(context).textTheme;
  return math.max(64, lineOf(context, type.titleSmall) + lineOf(context, type.bodySmall) + 20);
}

class ImageRowSlot {
  ImageRowSlot(TickerProvider vsync, this.id, this.row, {required double at, required double shown})
    : at = Moving(vsync, at),
      shown = Moving(vsync, shown),
      stir = Moving(vsync, 0),
      air = Moving(vsync, 1);

  final int id;
  ImageRow row;
  bool leaving = false;

  /// Its place in the list, counted in rows.
  final Moving at;
  final Moving shown;

  /// 1 as it is asked for again, on its way back to 0.
  final Moving stir;

  /// How much of it is there while it falls: it may be answered, and leave, before it has landed.
  final Moving air;

  /// On its way down from the keys: 0 there, 1 in its place. Null: it isn't.
  Moving? fall;

  void dispose() {
    for (final m in [at, shown, stir, air, ?fall]) {
      m.dispose();
    }
  }
}

/// The rows on the page, those on their way in and out too; [ImageFalling] draws the ones in the air.
class ImageRowList extends ChangeNotifier {
  final slots = <ImageRowSlot>[];
  int _next = 0;

  void _changed() => notifyListeners();
}

typedef ImageRowContent = Widget Function(BuildContext context, ImageRow row, Animation<double> shown);

/// [rows] in the window [live] has for them, [under] them the prints ([underHeight]; [extra] of it counts, nothing once
/// they go); they scroll in it when there are more. [landed]: this one was picked at row [landedFrom] of the list
/// before, and goes to its place from there. [dropped]: this one falls in from the keys; the songs of a text all do, one just
/// after the other. [nudged]: this one is there already, and stirs. [added]: the list comes back with these new on it, and in sight.
class ImageRows extends StatefulWidget {
  const ImageRows({
    super.key,
    required this.list,
    required this.rows,
    required this.live,
    required this.rowHeight,
    required this.extra,
    required this.underHeight,
    required this.landed,
    required this.landedFrom,
    required this.added,
    required this.dropped,
    required this.nudged,
    required this.under,
    required this.content,
  });

  final ImageRowList list;
  final List<ImageRow> rows;
  final LivePlan live;
  final double rowHeight;
  final double extra;
  final double underHeight;
  final String? landed;
  final double Function() landedFrom;
  final Set<String> added;
  final ImageBeat? dropped;
  final ImageBeat? nudged;
  final Widget under;
  final ImageRowContent content;

  @override
  State<ImageRows> createState() => _ImageRowsState();
}

class _ImageRowsState extends State<ImageRows> with TickerProviderStateMixin {
  final _scroll = ScrollController();
  final _awaited = <String>{};
  late final Moving _foot = Moving(this, widget.rows.length.toDouble());

  // What fell or stirred before the page was built has done so.
  late int _fell = widget.dropped?.n ?? 0;
  late int _stirred = widget.nudged?.n ?? 0;
  bool _begun = false;

  List<ImageRowSlot> get _slots => widget.list.slots;

  @override
  void initState() {
    super.initState();
    widget.list.addListener(_listChanged);
  }

  void _listChanged() => setState(() {});

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_begun) return;
    _begun = true;
    _sync();
  }

  @override
  void didUpdateWidget(ImageRows old) {
    super.didUpdateWidget(old);
    final first = widget.rows.firstOrNull;
    if ((first is HitRow || first is ListRow) && first.runtimeType != old.rows.firstOrNull?.runtimeType) {
      _after(() => _scroll.jumpTo(0));
    }
    _sync();
  }

  @override
  void dispose() {
    widget.list.removeListener(_listChanged);
    for (final s in _slots) {
      s.dispose();
    }
    _slots.clear();
    _foot.dispose();
    _scroll.dispose();
    super.dispose();
  }

  void _after(VoidCallback does) => WidgetsBinding.instance.addPostFrameCallback((_) {
    if (mounted && _scroll.hasClients) does();
  });

  void _scrollTo(double offset) {
    if (ImageSprings.reducedIn(context)) return _scroll.jumpTo(offset);
    unawaited(_scroll.animateTo(offset, duration: const Duration(milliseconds: 380), curve: Curves.easeOutCubic));
  }

  void _sync() {
    final reduced = ImageSprings.reducedIn(context);
    final rows = widget.rows;
    if (widget.dropped case final dropped? when dropped.n > _fell) {
      _fell = dropped.n;
      _awaited.clear();
      if (!reduced) _awaited.addAll(dropped.keys.map(SongRow.keyOf));
    }
    // Another list in its place: what comes back later was there before.
    if (rows.any((r) => r is HitRow || r is ListRow)) _awaited.clear();
    var falling = 0;
    final here = {
      for (final s in _slots)
        if (!s.leaving) s.row.key: s,
    };
    final first = here.isEmpty;
    if (first && rows.isNotEmpty && widget.added.isNotEmpty) {
      // They stand on top; or, not sure or not there, as prints under it.
      final top = rows.any((r) => r is SongRow && widget.added.contains(r.song.key));
      _after(() => top ? _scroll.jumpTo(0) : _scrollTo(_scroll.position.maxScrollExtent));
    }
    for (final (i, row) in rows.indexed) {
      if (here[row.key] case final old?) {
        old.row = row;
        old.at.to(i.toDouble(), ImageSprings.place, reduced: reduced);
        continue;
      }
      final lands = row.key == (widget.landed == null ? null : SongRow.keyOf(widget.landed!));
      // Those that would land out of sight are there with the rest.
      final falls = _awaited.remove(row.key) && i < _fallMost;
      final slot = ImageRowSlot(
        this,
        widget.list._next++,
        row,
        at: lands ? widget.landedFrom() : i.toDouble(),
        shown: lands ? 1 : 0,
      );
      _slots.add(slot);
      if (falls) {
        if (falling == 0) _after(() => _scrollTo(0));
        final fall = slot.fall = Moving(this, 0);
        unawaited(
          fall.go(1, ImageSprings.place, wait: falling++ * _nextRow).then((there) {
            // Leaving, it goes from the air.
            if (!there || !mounted || slot.leaving) return;
            slot.shown.snap(1);
            slot.fall = null;
            widget.list._changed();
            _afterFrame(fall.dispose);
          }),
        );
      } else if (lands) {
        slot.at.to(i.toDouble(), ImageSprings.place, reduced: reduced);
      } else {
        slot.shown.to(
          1,
          ImageSprings.place,
          reduced: reduced,
          wait: (first ? _firstRow : _nextRows) + math.min(i, 8) * _nextRow,
        );
      }
    }
    final keys = {for (final r in rows) r.key};
    for (final slot in here.values.where((s) => !keys.contains(s.row.key))) {
      slot.leaving = true;
      final going = slot.fall != null ? slot.air : slot.shown;
      unawaited(
        going.to(0, ImageSprings.close, reduced: reduced).then((there) {
          if (!there || !mounted) return;
          _slots.remove(slot);
          _afterFrame(slot.dispose);
          SchedulerBinding.instance.schedulerPhase == SchedulerPhase.persistentCallbacks
              ? _afterFrame(widget.list._changed)
              : widget.list._changed();
        }),
      );
    }
    _foot.to(rows.length.toDouble(), ImageSprings.place, reduced: reduced);
    _stir(reduced);
  }

  void _afterFrame(VoidCallback does) {
    var done = false;
    void once() {
      if (done) return;
      done = true;
      does();
    }

    WidgetsBinding.instance.addPostFrameCallback((_) => once());
    WidgetsBinding.instance.scheduleFrame();
  }

  void _stir(bool reduced) {
    final nudged = widget.nudged;
    if (nudged == null || nudged.n <= _stirred) return;
    _stirred = nudged.n;
    final key = SongRow.keyOf(nudged.key);
    final at = widget.rows.indexWhere((r) => r.key == key);
    if (at < 0) return;
    final top = at * widget.rowHeight;
    _after(() {
      if (top < _scroll.offset || top + widget.rowHeight > _scroll.offset + widget.live.rowsHeight) {
        _scrollTo(math.min(top, _scroll.position.maxScrollExtent));
      }
    });
    final slot = _slots.where((s) => !s.leaving && s.row.key == key).firstOrNull;
    if (slot != null && !reduced) unawaited(stirOnce(slot.stir));
  }

  bool _near(ImageRowSlot slot) {
    final h = widget.rowHeight;
    final top = slot.at.value * h - (_scroll.hasClients ? _scroll.offset : 0);
    return top > -_beyond * h && top < widget.live.rowsHeight + _beyond * h;
  }

  @override
  Widget build(BuildContext context) {
    final live = widget.live;
    final h = widget.rowHeight;
    return LiveAt(
      live: live,
      rect: () => Rect.fromLTWH(live.columnLeft, live.rowsTop, live.columnWidth, live.rowsHeight),
      child: ClipRSuperellipse(
        borderRadius: BorderRadius.circular(24),
        child: SingleChildScrollView(
          controller: _scroll,
          child: SizedBox(
            height: h * widget.rows.length + widget.extra,
            child: Stack(
              clipBehavior: Clip.none,
              children: [
                for (final slot in _slots)
                  Positioned(
                    key: ValueKey(slot.id),
                    left: 0,
                    right: 0,
                    top: 0,
                    height: h,
                    child: _Near(
                      moves: Listenable.merge([_scroll, live, slot.at.animation]),
                      near: () => _near(slot),
                      builder: (context) => AnimatedBuilder(
                        animation: Listenable.merge([slot.at.animation, slot.shown.animation, slot.stir.animation]),
                        child: ExcludeSemantics(
                          excluding: slot.leaving,
                          child: IgnorePointer(
                            ignoring: slot.leaving,
                            child: widget.content(context, slot.row, slot.shown.animation),
                          ),
                        ),
                        builder: (context, child) {
                          final v = slot.shown.value;
                          return Transform.translate(
                            offset: Offset(0, slot.at.value * h + (slot.leaving ? 0 : (1 - v) * _rise)),
                            child: Opacity(
                              opacity: step(.05, .75, v),
                              child: Transform.scale(scale: 1 - .04 * slot.stir.value, child: child),
                            ),
                          );
                        },
                      ),
                    ),
                  ),
                Positioned(
                  key: const ValueKey('under'),
                  left: 0,
                  right: 0,
                  top: 0,
                  height: widget.underHeight,
                  child: AnimatedBuilder(
                    animation: _foot.animation,
                    child: widget.under,
                    builder: (context, child) => Transform.translate(offset: Offset(0, _foot.value * h), child: child),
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

/// [builder] while it is in sight or nearly, else nothing.
class _Near extends StatefulWidget {
  const _Near({required this.moves, required this.near, required this.builder});

  final Listenable moves;
  final bool Function() near;
  final WidgetBuilder builder;

  @override
  State<_Near> createState() => _NearState();
}

class _NearState extends State<_Near> {
  late bool _is = widget.near();

  @override
  void initState() {
    super.initState();
    widget.moves.addListener(_look);
  }

  @override
  void didUpdateWidget(_Near old) {
    super.didUpdateWidget(old);
    old.moves.removeListener(_look);
    widget.moves.addListener(_look);
    _is = widget.near();
  }

  void _look() {
    if (!mounted || widget.near() == _is) return;
    if (SchedulerBinding.instance.schedulerPhase == SchedulerPhase.persistentCallbacks) {
      WidgetsBinding.instance.addPostFrameCallback((_) => _look());
      return;
    }
    setState(() => _is = !_is);
  }

  @override
  void dispose() {
    widget.moves.removeListener(_look);
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => _is ? widget.builder(context) : const SizedBox.shrink();
}

/// The songs in the air: each leaves the field its words were in ([fieldWidth]) and grows into its row on the way. Drawn
/// over the list and under the keys, so it comes out from behind them. Only layout and drawing run while it falls.
class ImageFalling extends StatelessWidget {
  const ImageFalling({
    super.key,
    required this.list,
    required this.live,
    required this.rowHeight,
    required this.fieldLeft,
    required this.fieldWidth,
    required this.content,
  });

  final ImageRowList list;
  final LivePlan live;
  final double rowHeight;
  final double Function() fieldLeft;
  final double Function() fieldWidth;
  final ImageRowContent content;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return IgnorePointer(
      child: ExcludeSemantics(
        child: ListenableBuilder(
          listenable: list,
          builder: (context, _) => Stack(
            children: [
              for (final slot in list.slots)
                if (slot.fall case final fall?)
                  LiveAt(
                    key: ValueKey(slot.id),
                    live: Listenable.merge([live, fall.animation, slot.at.animation]),
                    rect: () {
                      final v = fall.value;
                      return Rect.fromLTWH(
                        mix(fieldLeft(), live.columnLeft, v),
                        mix(live.toolsTop, live.rowsTop + slot.at.value * rowHeight, v),
                        mix(fieldWidth(), live.columnWidth, v),
                        mix(live.toolsHeight, rowHeight, v),
                      );
                    },
                    child: AnimatedBuilder(
                      animation: Listenable.merge([fall.animation, slot.air.animation]),
                      child: content(context, slot.row, kAlwaysCompleteAnimation),
                      builder: (context, child) => Opacity(
                        opacity: slot.air.share,
                        child: ClipRRect(
                          borderRadius: BorderRadius.circular(64),
                          child: ColoredBox(
                            color: scheme.surfaceContainerHighest.withValues(alpha: 1 - step(.55, 1, fall.value)),
                            child: child,
                          ),
                        ),
                      ),
                    ),
                  ),
            ],
          ),
        ),
      ),
    );
  }
}

/// What a row's pull to one side does: [label] on its pill and for a screen reader. [opens]: done as it is let go, the row
/// back at once; else the row goes all the way, says [done], and comes back.
@immutable
final class RowPullAction {
  const RowPullAction({
    required this.icon,
    required this.armedIcon,
    required this.label,
    required this.done,
    required this.onCommit,
    this.opens = false,
  });

  final ImageMark icon;
  final ImageMark armedIcon;
  final String label;
  final String done;
  final bool opens;
  final VoidCallback onCommit;
}

/// A row that is pulled aside (Android `SwipePillFrame`): behind it a pill as wide as the pull, quiet until the line,
/// then in the accent with what it will do.
class RowPull extends StatefulWidget {
  const RowPull({super.key, required this.toStart, required this.toEnd, required this.builder});

  final RowPullAction? toStart;
  final RowPullAction? toEnd;

  /// [pulled]: it covers its pill.
  final Widget Function(BuildContext context, bool pulled) builder;

  @override
  State<RowPull> createState() => _RowPullState();
}

class _RowPullState extends State<RowPull> with SingleTickerProviderStateMixin {
  static const _commit = .38;
  static const _fling = 1000.0;
  static const _readFor = .42;

  /// Towards the end is positive, whichever way the page runs.
  late final Moving _dx = Moving(this, 0);
  double _width = 1;
  bool _armed = false;
  int _committed = 0;
  bool _pulled = false;

  bool get _rtl => Directionality.of(context) == TextDirection.rtl;

  @override
  void initState() {
    super.initState();
    _dx.animation.addListener(() {
      final pulled = _dx.value != 0;
      if (pulled != _pulled) setState(() => _pulled = pulled);
    });
  }

  @override
  void dispose() {
    _dx.dispose();
    super.dispose();
  }

  void _drag(DragUpdateDetails d) {
    if (_committed != 0) return;
    final to = _dx.value + (_rtl ? -d.delta.dx : d.delta.dx);
    _dx.snap(to.clamp(widget.toStart == null ? 0 : -_width, widget.toEnd == null ? 0 : _width));
    final armed = _dx.value.abs() >= _width * _commit;
    if (armed != _armed) {
      YoinHaptics.tick();
      setState(() => _armed = armed);
    }
  }

  void _end(DragEndDetails d) {
    if (_committed != 0) return;
    final v = (d.primaryVelocity ?? 0) * (_rtl ? -1 : 1);
    final start = widget.toStart, end = widget.toEnd;
    if (start != null && _dx.value < 0 && (_armed || v < -_fling)) {
      _does(start, -1);
    } else if (end != null && _dx.value > 0 && (_armed || v > _fling)) {
      _does(end, 1);
    } else {
      _home();
    }
  }

  void _home() {
    _dx.to(0, ImageSprings.quick, reduced: ImageSprings.reducedIn(context));
    if (_armed) setState(() => _armed = false);
  }

  void _does(RowPullAction action, int way) {
    YoinHaptics.confirm();
    if (action.opens || ImageSprings.reducedIn(context)) {
      action.onCommit();
      _home();
      return;
    }
    setState(() {
      _armed = true;
      _committed = way;
    });
    unawaited(
      _dx.go(way * _width, ImageSprings.place).then((there) async {
        action.onCommit();
        if (!there || !mounted) return;
        await _dx.go(0, ImageSprings.place, wait: _readFor);
        if (!mounted) return;
        setState(() {
          _committed = 0;
          _armed = false;
        });
      }),
    );
  }

  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, constraints) {
      _width = math.max(1, constraints.maxWidth);
      return GestureDetector(
        excludeFromSemantics: true,
        onHorizontalDragUpdate: widget.toStart == null && widget.toEnd == null ? null : _drag,
        onHorizontalDragEnd: widget.toStart == null && widget.toEnd == null ? null : _end,
        onHorizontalDragCancel: () {
          if (_committed == 0 && _dx.value != 0) _home();
        },
        child: ClipRect(
          child: AnimatedBuilder(
            animation: _dx.animation,
            child: widget.builder(context, _pulled),
            builder: (context, child) {
              final dx = _dx.value;
              final action = dx < 0 ? widget.toStart : widget.toEnd;
              return Stack(
                fit: StackFit.expand,
                children: [
                  if (dx != 0 && action != null)
                    PositionedDirectional(
                      top: 0,
                      bottom: 0,
                      start: dx > 0 ? 0 : null,
                      end: dx < 0 ? 0 : null,
                      width: math.max(0, math.min(_width, dx.abs()) - 4),
                      child: _RowPill(action: action, armed: _armed, said: _committed != 0),
                    ),
                  Transform.translate(offset: Offset(_rtl ? -dx : dx, 0), child: child),
                ],
              );
            },
          ),
        ),
      );
    },
  );
}

class _RowPill extends StatelessWidget {
  const _RowPill({required this.action, required this.armed, required this.said});

  final RowPullAction action;
  final bool armed;
  final bool said;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final ink = armed ? scheme.onPrimary : scheme.onSurface;
    return ExcludeSemantics(
      child: SprungColor(
        color: armed ? scheme.primary : imageQuiet(scheme),
        builder: (context, ground) => ClipRRect(
          borderRadius: BorderRadius.circular(64),
          child: ColoredBox(
            color: ground,
            child: OverflowBox(
              maxWidth: double.infinity,
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  PoppingMark(armed ? action.armedIcon : action.icon, color: ink),
                  if (armed) ...[
                    const SizedBox(width: 8),
                    Text(
                      said ? action.done : action.label,
                      maxLines: 1,
                      style: Theme.of(context).textTheme.titleSmall?.copyWith(color: ink),
                    ),
                  ],
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// A song of the list. Found: a tap plays it (the cover turns while it does) and pauses it, a long press opens its menu;
/// its key keeps it, and while it plays one more swaps it. Pulled to the start it is kept too, to the end it is swapped.
/// Still being looked for, it has its words and the loader the cover will grow out of; not asked about, a cloud.
class ImageSongRow extends StatelessWidget {
  const ImageSongRow(this.row, {super.key, required this.shown, required this.model, required this.onMenu});

  final SongRow row;
  final Animation<double> shown;
  final InboxImageModel model;
  final ValueChanged<String> onMenu;

  @override
  Widget build(BuildContext context) {
    final song = row.song;
    final scheme = Theme.of(context).colorScheme;
    final s = model.wording.image;
    final inbox = model.wording.inbox;
    final looking = song.state == ImageSongState.looking;
    void swap() => model.openWords(song.key);
    void save() => unawaited(model.save(song.key));
    const swapMark = ImageMark.swap;
    return RowPull(
      toStart: song.found && !song.saved
          ? RowPullAction(
              icon: const ImageMark(YoinSymbols.libraryAdd),
              armedIcon: const ImageMark(YoinSymbols.libraryAdded),
              label: s.save,
              done: s.saved,
              onCommit: save,
            )
          : null,
      toEnd: looking
          ? null
          : RowPullAction(
              icon: swapMark,
              armedIcon: swapMark,
              label: s.swap,
              done: s.swap,
              opens: true,
              onCommit: swap,
            ),
      builder: (context, pulled) => Stack(
        fit: StackFit.expand,
        children: [
          Sprung(
            value: row.now ? 1 : 0,
            up: ImageSprings.close,
            builder: (context, v, _) {
              final now = v.clamp(0.0, 1.0);
              final ink = Color.lerp(scheme.onSurface, scheme.onPrimaryContainer, now)!;
              return ImageTap(
                onTap: looking ? null : () => unawaited(model.play(song.key)),
                label: [song.title, ?song.artist].where((t) => t.isNotEmpty).join(', '),
                value: switch (song.state) {
                  ImageSongState.looking => s.lookingOne,
                  ImageSongState.unlooked => s.unlooked,
                  _ => null,
                },
                hint: !song.found
                    ? s.lookAgain
                    : row.playing
                    ? s.pause
                    : inbox.play,
                onLongPress: song.found ? () => onMenu(song.key) : null,
                longPressHint: s.more,
                actions: {
                  if (song.found && !song.saved) CustomSemanticsAction(label: s.save): save,
                  if (!looking) CustomSemanticsAction(label: s.swap): swap,
                  // Every song goes the same way; one still looked for has no other.
                  CustomSemanticsAction(label: s.remove): () => unawaited(model.remove(song.key)),
                },
                builder: (context, press) => DecoratedBox(
                  // At rest the page shows through (a row in the air has its own ground); pulled, it covers its pill.
                  decoration: ShapeDecoration(
                    shape: const StadiumBorder(),
                    color: now == 0 && press == 0 && !pulled
                        ? null
                        : Color.lerp(
                            Color.lerp(scheme.surfaceContainerLow, scheme.onSurface, .06 * press),
                            scheme.primaryContainer,
                            now,
                          ),
                  ),
                  child: Stack(
                    fit: StackFit.expand,
                    children: [
                      if (song.state == ImageSongState.unlooked)
                        _RowMark(YoinSymbols.cloudOffline, shown: shown)
                      else
                        // The cover grows out of the shape that was looking.
                        Sprung.arrival(
                          shown: looking,
                          builder: (context, seeking, _) => Stack(
                            fit: StackFit.expand,
                            children: [
                              if (!looking)
                                _RowCover(
                                  url: song.coverUrl,
                                  shown: shown,
                                  grown: 1 - seeking.clamp(0.0, 1.0),
                                  press: press,
                                  held: now,
                                  turning: row.playing,
                                ),
                              if (looking || seeking > .01) RowLoader(shown: shown, size: math.max(0, seeking)),
                            ],
                          ),
                        ),
                      _RowText(
                        title: song.title,
                        line: song.artist ?? '',
                        shown: shown,
                        ink: ink,
                        under: ink.withValues(alpha: .78),
                        end: !song.found
                            ? 24
                            : row.now
                            ? 116
                            : 64,
                      ),
                    ],
                  ),
                ),
              );
            },
          ),
          // Whoever hears the wrong song looks here: the row that plays says it can be another.
          if (song.found)
            PositionedDirectional(
              end: 60,
              top: 0,
              bottom: 0,
              child: Sprung.arrival(
                shown: row.now,
                builder: (context, there, _) => !row.now && there < .01
                    ? const SizedBox.shrink()
                    : _RowKey(
                        mark: swapMark,
                        label: '${s.swap} ${song.title}',
                        color: scheme.onPrimaryContainer,
                        shown: shown,
                        there: there.clamp(0.0, 1.0),
                        onTap: row.now ? swap : null,
                      ),
              ),
            ),
          if (song.found)
            PositionedDirectional(
              end: 8,
              top: 0,
              bottom: 0,
              child: _RowKey(
                mark: ImageMark(song.saved ? YoinSymbols.libraryAdded : YoinSymbols.libraryAdd),
                label: '${song.saved ? s.saved : s.save} ${song.title}',
                color: row.now
                    ? scheme.onPrimaryContainer
                    : song.saved
                    ? scheme.primary
                    : scheme.onSurfaceVariant,
                shown: shown,
                onTap: song.saved ? null : save,
              ),
            ),
        ],
      ),
    );
  }
}

/// What is wrong in a few words, and the key that helps.
class ImageWayOnRow extends StatelessWidget {
  const ImageWayOnRow({super.key, required this.text, required this.label, required this.shown, required this.onTap});

  final String text;
  final String label;
  final Animation<double> shown;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final type = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.only(start: 24, end: 8),
      child: Row(
        children: [
          Expanded(
            child: Text(
              text,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: type.bodyMedium?.copyWith(color: scheme.onSurfaceVariant),
            ),
          ),
          const SizedBox(width: 12),
          ImageTap(
            onTap: onTap,
            label: label,
            builder: (context, press) => Transform.scale(
              scale: 1 - .04 * press,
              child: Container(
                constraints: const BoxConstraints(minHeight: 48),
                padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 12),
                decoration: ShapeDecoration(color: imageQuiet(scheme), shape: const StadiumBorder()),
                child: Text(
                  label,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: type.titleSmall?.copyWith(color: scheme.onSurface),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// A song it may be: a tap takes it, its cover lets it be heard first.
class ImageHitRow extends StatelessWidget {
  const ImageHitRow(this.hit, {super.key, required this.shown, required this.model, required this.onTap});

  final ImageHitUi hit;
  final Animation<double> shown;
  final InboxImageModel model;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final type = Theme.of(context).textTheme;
    final s = model.wording.image;
    final length = hit.length;
    return Stack(
      fit: StackFit.expand,
      children: [
        _TapRow(
          label: [hit.title, hit.line, ?length].where((t) => t.isNotEmpty).join(', '),
          value: hit.current ? s.current : null,
          hint: s.confirm,
          onTap: onTap,
          builder: (context, press) => [
            _RowText(title: hit.title, line: hit.line, shown: shown, ink: scheme.onSurface),
            if (hit.current || length != null)
              Align(
                alignment: AlignmentDirectional.centerEnd,
                child: Padding(
                  padding: const EdgeInsetsDirectional.only(end: 20),
                  child: hit.current
                      ? Icon(YoinSymbols.check, size: 24, color: scheme.primary)
                      : Text(length!, style: type.bodySmall?.copyWith(color: scheme.onSurfaceVariant)),
                ),
              ),
          ],
        ),
        // Over the row, its own place for a finger and for a screen reader.
        PositionedDirectional(
          start: 0,
          top: 0,
          bottom: 0,
          width: 64,
          child: ImageTap(
            label: '${hit.heard ? s.pause : model.wording.inbox.play} ${hit.title}',
            onTap: () => unawaited(model.hear(hit)),
            builder: (context, press) => Sprung(
              value: hit.heard ? 1 : 0,
              up: ImageSprings.close,
              builder: (context, held, _) => _RowCover(
                url: hit.coverUrl,
                shown: shown,
                press: 2 * press,
                held: held.clamp(0.0, 1.0),
                turning: hit.heard,
              ),
            ),
          ),
        ),
      ],
    );
  }
}

/// A playlist they can go into; once they are, a check and its colour.
class ImageListRow extends StatelessWidget {
  const ImageListRow(this.list, {super.key, required this.shown, required this.model});

  final ImageListUi list;
  final Animation<double> shown;
  final InboxImageModel model;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final s = model.wording.image;
    return Sprung(
      value: list.on ? 1 : 0,
      up: ImageSprings.close,
      builder: (context, on, _) => _TapRow(
        label: list.name,
        value: list.on ? s.inList : null,
        hint: s.addAll,
        onTap: () => model.addToPlaylist(list.key),
        ground: Color.lerp(scheme.surfaceContainerLow, imageQuiet(scheme), on.clamp(0.0, 1.0)),
        builder: (context, press) => [
          _RowCover(url: list.coverUrl, shown: shown, press: press, icon: YoinSymbols.playlist, name: list.name),
          _RowText(title: list.name, line: '', shown: shown, ink: scheme.onSurface),
          Align(
            alignment: AlignmentDirectional.centerEnd,
            child: Padding(
              padding: const EdgeInsetsDirectional.only(end: 20),
              child: PoppingMark(
                ImageMark(list.on ? YoinSymbols.check : YoinSymbols.add),
                color: list.on ? scheme.primary : scheme.onSurfaceVariant,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _TapRow extends StatelessWidget {
  const _TapRow({
    required this.label,
    required this.value,
    required this.hint,
    required this.onTap,
    required this.builder,
    this.ground,
  });

  final String label;
  final String? value;
  final String hint;
  final VoidCallback onTap;
  final Color? ground;
  final List<Widget> Function(BuildContext context, double press) builder;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return ImageTap(
      onTap: onTap,
      haptic: YoinHaptics.confirm,
      label: label,
      value: value,
      hint: hint,
      builder: (context, press) => DecoratedBox(
        decoration: ShapeDecoration(
          color: Color.lerp(ground ?? scheme.surfaceContainerLow, scheme.onSurface, .06 * press),
          shape: const StadiumBorder(),
        ),
        child: Stack(fit: StackFit.expand, children: builder(context, press)),
      ),
    );
  }
}

class ImageSaidRow extends StatelessWidget {
  const ImageSaidRow(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const EdgeInsets.symmetric(horizontal: 24),
      child: Text(
        text,
        maxLines: 2,
        overflow: TextOverflow.ellipsis,
        textAlign: TextAlign.center,
        style: Theme.of(context).textTheme.bodyMedium?.copyWith(color: Theme.of(context).colorScheme.onSurfaceVariant),
      ),
    ),
  );
}

/// What is being looked for: one shape turning into the next, until the cover grows out of it.
class RowLoader extends StatelessWidget {
  const RowLoader({super.key, required this.shown, this.size = 1});

  final Animation<double> shown;
  final double size;

  @override
  Widget build(BuildContext context) => Align(
    alignment: AlignmentDirectional.centerStart,
    child: Padding(
      padding: const EdgeInsetsDirectional.only(start: 8),
      child: AnimatedBuilder(
        animation: shown,
        child: const SizedBox.square(dimension: 48, child: Center(child: ImageLoader(size: 36))),
        builder: (context, child) => Transform.scale(scale: shown.value.clamp(0.0, 1.0) * size, child: child),
      ),
    ),
  );
}

class _RowMark extends StatelessWidget {
  const _RowMark(this.icon, {required this.shown});

  final IconData icon;
  final Animation<double> shown;

  @override
  Widget build(BuildContext context) => Align(
    alignment: AlignmentDirectional.centerStart,
    child: Padding(
      padding: const EdgeInsetsDirectional.only(start: 8),
      child: AnimatedBuilder(
        animation: shown,
        child: SizedBox.square(
          dimension: 48,
          child: Icon(icon, size: 24, color: Theme.of(context).colorScheme.onSurfaceVariant),
        ),
        builder: (context, child) => Transform.scale(scale: mix(.6, 1, math.max(0, shown.value)), child: child),
      ),
    ),
  );
}

/// A cover at the row's start: square at rest, round and turning while it plays.
class _RowCover extends StatefulWidget {
  const _RowCover({
    required this.url,
    required this.shown,
    this.grown = 1,
    required this.press,
    this.held = 0,
    this.turning = false,
    this.icon = YoinSymbols.musicNote,
    this.name,
  });

  final String? url;
  final Animation<double> shown;
  final double grown;
  final double press;
  final double held;
  final bool turning;
  final IconData icon;
  final String? name;

  @override
  State<_RowCover> createState() => _RowCoverState();
}

class _RowCoverState extends State<_RowCover> with SingleTickerProviderStateMixin {
  late final _turn = AnimationController(
    vsync: this,
    duration: Duration(milliseconds: (360 / _turnSpeed * 1000).round()),
  );

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _spin();
  }

  @override
  void didUpdateWidget(_RowCover old) {
    super.didUpdateWidget(old);
    _spin();
  }

  void _spin() {
    final turns = widget.turning && !ImageSprings.reducedIn(context);
    if (turns == _turn.isAnimating) return;
    turns ? _turn.repeat() : _turn.stop();
  }

  @override
  void dispose() {
    _turn.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Align(
    alignment: AlignmentDirectional.centerStart,
    child: Padding(
      padding: const EdgeInsetsDirectional.only(start: 8),
      child: AnimatedBuilder(
        animation: Listenable.merge([widget.shown, _turn]),
        child: SizedBox.square(
          dimension: 48,
          child: MediaArtwork(
            url: widget.url,
            fallbackIcon: widget.icon,
            letterName: widget.name,
            radius: mix(8, 24, widget.held),
            decodeWidth: 160,
          ),
        ),
        builder: (context, child) => Transform.rotate(
          // It keeps the turn it stopped at while it is held, and is straight again once it isn't.
          angle: _turn.value * 2 * math.pi * widget.held,
          child: Transform.scale(
            scale: mix(.6, 1, math.max(0, widget.shown.value * widget.grown)) * (1 - .06 * widget.press),
            child: child,
          ),
        ),
      ),
    ),
  );
}

class _RowText extends StatelessWidget {
  const _RowText({
    required this.title,
    required this.line,
    required this.shown,
    required this.ink,
    this.under,
    this.end = 64,
  });

  final String title;
  final String line;
  final Animation<double> shown;
  final Color ink;
  final Color? under;
  final double end;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final type = Theme.of(context).textTheme;
    final back = Directionality.of(context) == TextDirection.rtl ? 12.0 : -12.0;
    return AnimatedBuilder(
      animation: shown,
      builder: (context, child) =>
          Transform.translate(offset: Offset((1 - shown.value.clamp(0.0, 1.0)) * back, 0), child: child),
      child: Align(
        alignment: AlignmentDirectional.centerStart,
        child: Padding(
          padding: EdgeInsetsDirectional.only(start: 72, end: end),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                title,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: type.titleSmall?.copyWith(color: ink),
              ),
              if (line.trim().isNotEmpty)
                Text(
                  line,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: type.bodySmall?.copyWith(color: under ?? scheme.onSurfaceVariant),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

/// A key at a row's end.
class _RowKey extends StatelessWidget {
  const _RowKey({
    required this.mark,
    required this.label,
    required this.color,
    required this.shown,
    required this.onTap,
    this.there = 1,
  });

  final ImageMark mark;
  final String label;
  final Color color;
  final Animation<double> shown;
  final double there;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => Center(
    child: SizedBox.square(
      dimension: 48,
      child: ImageTap(
        label: label,
        onTap: onTap,
        haptic: YoinHaptics.confirm,
        builder: (context, press) => AnimatedBuilder(
          animation: shown,
          child: Center(child: PoppingMark(mark, color: color)),
          builder: (context, child) => Opacity(
            opacity: step(.05, .75, shown.value * there),
            child: Transform.scale(scale: 1 - .06 * press, child: child),
          ),
        ),
      ),
    ),
  );
}
