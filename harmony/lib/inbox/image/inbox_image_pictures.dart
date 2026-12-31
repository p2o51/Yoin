/// An opened Inbox picture's pictures (YOI-226; Android
/// InboxImagePictures.kt, InboxImagePicture.kt): side by side, one in view,
/// its songs' names marked in their covers' colours; while words are chosen, those are what is tapped or slid across.
library;

import 'dart:io';
import 'dart:math' as math;

import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart';
import 'package:flutter/services.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../data/inbox/image/word_tiles.dart';
import '../../home/widgets/cover_palette.dart';
import '../../nowplaying/haptics.dart';
import '../../ui/component/artwork_image.dart' show artworkImageProvider;
import 'inbox_image_live.dart';
import 'inbox_image_parts.dart';
import 'inbox_image_plan.dart';
import 'inbox_image_state.dart';
import 'inbox_image_strings.dart';
import 'inbox_image_words.dart';

/// "微博截图", "截图", "照片".
String pictureName(InboxImageStrings s, {required bool screenshot, String? appName}) => switch ((screenshot, appName)) {
  (true, final app?) => s.screenshotFrom(app),
  (true, null) => s.screenshot,
  (false, final app) => app ?? s.photo,
};

/// The width a kept picture is read at to fill [pixels]: in steps, so a column that slides wider reads it again
/// once or twice and not on every frame.
int inboxDecodeWidth(double pixels) => math.max(1, (pixels / 240).ceil()) * 240;

const double _corner = 32;
const double _stageAir = 8;
const double _holdBack = .2;
const double _flick = 400;
const double _turnFrom = .35;
const Duration _wheelRest = Duration(milliseconds: 220);
const double _zoomMost = 5;
const double _reach = 10;

/// A song's name on the picture: the boxes of the marker's strokes, in the picture's px.
@immutable
final class NameMark {
  const NameMark(this.key, this.boxes);

  final String key;
  final List<TiltedBox> boxes;
}

List<NameMark> marksOn(ImagePictureUi picture, List<ImageSongUi> songs) => [
  for (final song in songs)
    if (song.places[picture.id] case final places?)
      if (spansOf(picture.lines, places) case final spans when spans.isNotEmpty)
        NameMark(song.key, [
          for (final s in spans) (rect: markBox(picture.lines[s.line], s), tilt: tiltOf(picture.lines[s.line])),
        ]),
];

/// A picture in the row of them.
class _Slot {
  _Slot(this.picture, this.live, {required this.seen});

  ImagePictureUi picture;
  final LivePicture live;
  bool leaving = false;

  /// It has been in view: its marks don't draw themselves anew.
  bool seen;

  /// What it was last placed for; null: never.
  (double, double, double, String)? placed;
}

/// What the finger does.
enum _Doing { turn, shift, pan, pick, nothing }

/// The pictures, one in view. A pull to the side goes on to the next, under the finger all the way; words being chosen,
/// a stroke that begins on one picks words, and only one that begins beside them turns the picture. Two fingers make it
/// larger; then it is moved about until its edge is reached. A tap on a name puts that song right ([onSwap]); elsewhere
/// it gives the picture all the room ([onBig], where it was tapped as a share of its height).
class ImagePictures extends StatefulWidget {
  const ImagePictures({
    super.key,
    required this.state,
    required this.plan,
    required this.live,
    required this.space,
    required this.big,
    required this.looked,
    required this.onTurn,
    required this.onSwap,
    required this.onBig,
    required this.onPick,
  });

  final InboxImageScreenState state;
  final ImagePlan plan;
  final LivePlan live;
  final ImageSpace space;
  final bool big;

  /// Where it was tapped to be enlarged, a share of its height: that stays in sight. Null: it wasn't.
  final double? looked;
  final ValueChanged<int> onTurn;
  final ValueChanged<String> onSwap;
  final ValueChanged<double> onBig;
  final void Function(Set<int> words, {required bool on}) onPick;

  @override
  State<ImagePictures> createState() => _ImagePicturesState();
}

class _ImagePicturesState extends State<ImagePictures> with TickerProviderStateMixin {
  final _slots = <_Slot>[];
  late final Moving _at = Moving(this, widget.state.at.toDouble());
  bool _reduced = false;
  bool _built = false;
  bool _focused = false;

  InboxImageScreenState get _state => widget.state;
  bool get _several => _state.pictures.length > 1;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _reduced = ImageSprings.reducedIn(context);
    if (_built) return;
    _built = true;
    for (final (i, p) in _state.pictures.indexed) {
      _slots.add(
        _Slot(p, LivePicture(this, widget.plan.frame(p.ratio), place: i.toDouble(), shown: 1), seen: i != _state.at),
      );
    }
    _place(moved: true);
  }

  @override
  void didUpdateWidget(ImagePictures old) {
    super.didUpdateWidget(old);
    _syncSlots();
    if (_at.target != _state.at.toDouble()) _at.to(_state.at.toDouble(), ImageSprings.place, reduced: _reduced);
    _place(moved: !sameWindow(old.space, widget.space));
  }

  void _syncSlots() {
    final here = {
      for (final s in _slots)
        if (!s.leaving) s.picture.id: s,
    };
    for (final (i, picture) in _state.pictures.indexed) {
      final old = here[picture.id];
      if (old != null) {
        old.picture = picture;
        old.live.place.to(i.toDouble(), ImageSprings.place, reduced: _reduced);
      } else {
        final live = LivePicture(this, widget.plan.frame(picture.ratio), place: i.toDouble(), shown: 0);
        _slots.add(_Slot(picture, live, seen: true));
        live.shown.to(1, ImageSprings.place, reduced: _reduced);
      }
    }
    final ids = {for (final p in _state.pictures) p.id};
    for (final slot in here.values.where((s) => !ids.contains(s.picture.id))) {
      slot.leaving = true;
      slot.live.shown.to(0, ImageSprings.close, reduced: _reduced).then((there) {
        if (!there || !mounted) return;
        setState(() => _slots.remove(slot));
        // Still listened to in this frame.
        WidgetsBinding.instance.addPostFrameCallback((_) => slot.live.dispose());
      });
    }
  }

  /// The pictures on their way to their frames, and up or down to what is to be seen of them.
  void _place({required bool moved}) {
    for (final slot in _slots) {
      if (slot.leaving) continue;
      final own = slot.live;
      final picture = slot.picture;
      final frame = widget.plan.frame(picture.ratio);
      final current = picture.id == _state.picture?.id;
      final first = slot.placed == null;
      final still = _reduced || moved || first;
      own.width.to(frame.width, ImageSprings.place, reduced: still);
      own.height.to(frame.height, ImageSprings.place, reduced: still);
      final words = _state.words;
      if (!(words != null && current)) {
        own.shift.to(0, ImageSprings.place, reduced: _reduced);
        own.zoom.to(1, ImageSprings.place, reduced: _reduced);
      }
      final seen = _toSee(picture, frame, current);
      final now = (frame.height, frame.imageHeight, words == null ? 0.0 : 1.0, '${seen ?? ''}');
      if (slot.placed == now) continue;
      slot.placed = now;
      final to = panFor(frame, seen, _aim(own.pan), zoom: words != null ? own.zoom.value : 1);
      own.pan.to(to, ImageSprings.place, reduced: _reduced || first);
    }
  }

  static double _aim(Moving value) => value.target.isNaN ? value.value : value.target;

  /// The heights in [picture] that are to be seen; null: it stays as it is.
  List<double>? _toSee(ImagePictureUi picture, PictureFrame frame, bool current) {
    final state = _state;
    if (widget.looked case final looked? when widget.big && current) return [looked * frame.imageHeight];
    // Chosen by hand: the picture stays where the finger is.
    if (state.mode == ImageMode.words) return null;
    final scale = picture.width > 0 ? frame.width / picture.width : 1.0;
    final marks = marksOn(picture, state.songs);
    List<double> middles(Iterable<NameMark> of) => [
      for (final m in of)
        for (final b in m.boxes) b.rect.center.dy * scale,
    ];
    if (state.words case final words?) {
      final own = marks.where((m) => m.key == words.target);
      return own.isEmpty ? null : middles(own);
    }
    final playing = middles(marks.where((m) => state.nowKey == null || !state.playing || m.key == state.nowKey));
    if (playing.isNotEmpty) return playing;
    final all = middles(marks);
    return all.isEmpty ? null : all;
  }

  @override
  void dispose() {
    for (final slot in _slots) {
      slot.live.dispose();
    }
    _at.dispose();
    super.dispose();
  }

  // ── the finger ────────────────────────────────────────────────────────────

  /// Where it went down, and what it has done since.
  Offset? _down;
  final _fingers = <int>{};
  bool _pinched = false;
  _Doing? _doing;
  double _held = 0;
  double _lastScale = 1;
  (int, bool)? _anchor;
  int _over = -1;
  Duration _wheeled = Duration.zero;

  _Slot? get _here {
    final id = _state.picture?.id;
    return _slots.where((s) => !s.leaving && s.picture.id == id).firstOrNull;
  }

  /// The top left corner of [slot]'s window on the stage.
  Offset _corners(_Slot slot) => Offset(
    widget.live.middle - slot.live.width.value / 2 + (slot.live.place.value - _at.value) * widget.plan.step,
    (widget.live.height - slot.live.height.value) / 2,
  );

  double _scaleOf(_Slot slot) => slot.live.width.value / math.max(1, slot.picture.width);

  /// The picture's px under [at] of the stage; null beside its window.
  Offset? _under(_Slot slot, Offset at) {
    final own = slot.live;
    final in_ = at - _corners(slot);
    if (!(Offset.zero & Size(own.width.value, own.height.value)).contains(in_)) return null;
    return (in_ - Offset(own.shift.value, own.pan.value)) / own.zoom.value / _scaleOf(slot);
  }

  List<WordSpot> _spots(_Slot slot) {
    final words = _state.words;
    if (words == null) return const [];
    final picks = slot.picture.id == _state.picture?.id
        ? ImagePicks(words.tiles, words.picked)
        : words.beside[slot.picture.id] ?? const ImagePicks();
    final before = _spotted[slot.picture.id];
    if (before != null && identical(before.$1, picks.tiles) && identical(before.$2, slot.picture.lines)) {
      return before.$3;
    }
    final spots = wordSpots(slot.picture.lines, picks.tiles);
    _spotted[slot.picture.id] = (picks.tiles, slot.picture.lines, spots);
    return spots;
  }

  final _spotted = <String, (Object, Object, List<WordSpot>)>{};

  WordSpot? _wordAt(Offset at) {
    final slot = _here;
    final on = slot == null ? null : _under(slot, at);
    return on == null ? null : wordAt(_spots(slot!), on, _reach / _scaleOf(slot));
  }

  bool _picked(int word) => _state.words?.picked.contains(word) ?? false;

  void _tap(Offset at) {
    final slot = _here;
    final on = slot == null ? null : _under(slot, at);
    if (on == null || _state.busy) return;
    if (_state.words != null) {
      final word = _wordAt(at);
      if (word == null) return;
      YoinHaptics.tick();
      widget.onPick({word.index}, on: !_picked(word.index));
      return;
    }
    if (_state.mode != ImageMode.songs) return;
    final reach = _reach / _scaleOf(slot!) / 2;
    final name = marksOn(
      slot.picture,
      _state.songs,
    ).where((m) => m.boxes.any((b) => distanceTo(b, on) <= reach)).firstOrNull;
    if (name != null) {
      YoinHaptics.click();
      widget.onSwap(name.key);
    } else if (widget.plan.growsFor(slot.picture.ratio)) {
      YoinHaptics.click();
      widget.onBig(on.dy * _scaleOf(slot) / widget.plan.frame(slot.picture.ratio).imageHeight);
    }
  }

  void _turn(int to, [double velocity = 0]) {
    final target = math.max(0, math.min(to, _state.pictures.length - 1));
    if (target != _state.at) {
      YoinHaptics.tick();
      widget.onTurn(target);
    }
    _reduced ? _at.snap(target.toDouble()) : _at.go(target.toDouble(), ImageSprings.place, velocity: velocity);
  }

  void _start(ScaleStartDetails d) {
    _doing = null;
    _lastScale = 1;
    _over = -1;
  }

  void _update(ScaleUpdateDetails d) {
    final slot = _here;
    if (slot == null) return;
    if (d.pointerCount >= 2 || d.scale != 1) {
      _pinched = true;
      _pinch(slot, d);
      return;
    }
    // Once it was two, the last finger to go neither drags nor picks.
    if (_pinched) return;
    final by = d.focalPointDelta;
    final doing = _doing ??= _begin(slot, d);
    final own = slot.live;
    final frame = widget.plan.frame(slot.picture.ratio);
    switch (doing) {
      case _Doing.nothing:
        break;
      case _Doing.pick:
        final word = _wordAt(d.localFocalPoint)?.index;
        if (word == null || word == _over) return;
        _over = word;
        YoinHaptics.tick();
        widget.onPick(WordTiles.range(_anchor!.$1, word), on: _anchor!.$2);
      case _Doing.shift:
        _held = (_held + by.dx).clamp(own.leastShift(frame), 0);
        own.shift.snap(_held);
      case _Doing.turn:
        _held -= by.dx / widget.plan.step;
        final last = math.max(0, _state.pictures.length - 1).toDouble();
        _at.snap(
          _held < 0
              ? _held * _holdBack
              : _held > last
              ? last + (_held - last) * _holdBack
              : _held,
        );
      case _Doing.pan:
        _held += by.dy;
        final least = own.leastPan(frame);
        own.pan.snap(
          _held > 0
              ? _held * _holdBack
              : _held < least
              ? least + (_held - least) * _holdBack
              : _held,
        );
    }
  }

  /// What a single finger that has begun to move is for.
  _Doing _begin(_Slot slot, ScaleUpdateDetails d) {
    final way = _down == null ? d.focalPointDelta : d.localFocalPoint - _down!;
    final own = slot.live;
    final frame = widget.plan.frame(slot.picture.ratio);
    if (way.dx.abs() <= way.dy.abs()) {
      _held = own.pan.value;
      return own.leastPan(frame) < -1 ? _Doing.pan : _Doing.nothing;
    }
    if (_down case final down? when _state.words != null) {
      if (_wordAt(down) case final word?) {
        _anchor = (word.index, !_picked(word.index));
        return _Doing.pick;
      }
    }
    final least = own.leastShift(frame);
    if (least < 0 && (way.dx > 0 ? own.shift.value < 0 : own.shift.value > least)) {
      _held = own.shift.value;
      return _Doing.shift;
    }
    _held = _at.value;
    return _several ? _Doing.turn : _Doing.nothing;
  }

  void _pinch(_Slot slot, ScaleUpdateDetails d) {
    final own = slot.live;
    final frame = widget.plan.frame(slot.picture.ratio);
    final before = own.zoom.value;
    final zoom = (before * d.scale / _lastScale).clamp(1.0, _zoomMost);
    _lastScale = d.scale;
    // What is between the fingers stays there.
    final at = d.localFocalPoint - _corners(slot) - d.focalPointDelta;
    final x = at.dx - (at.dx - own.shift.value) * zoom / before + d.focalPointDelta.dx;
    final y = at.dy - (at.dy - own.pan.value) * zoom / before + d.focalPointDelta.dy;
    final wasLarge = before > 1.01;
    own.zoom.snap(zoom);
    own.shift.snap(x.clamp(math.min(0, frame.width * (1 - zoom)), 0));
    own.pan.snap(y.clamp(math.min(0, frame.height - frame.imageHeight * zoom), 0));
    // Made larger by hand it is read once more, larger.
    if (wasLarge != zoom > 1.01) setState(() {});
  }

  void _end(ScaleEndDetails d) {
    final doing = _doing;
    _doing = null;
    if (_pinched) return;
    final slot = _here;
    final v = d.velocity.pixelsPerSecond;
    switch (doing) {
      case _Doing.turn:
        final gone = _held - _state.at;
        // A flick, or a good part of the way; never past the next one.
        final to = v.dx.abs() > _flick
            ? _state.at - (v.dx * gone <= 0 ? v.dx.sign.toInt() : 0)
            : gone.abs() > _turnFrom
            ? _state.at + gone.sign.toInt()
            : _state.at;
        _turn(to, -v.dx / widget.plan.step);
      case _Doing.pan when slot != null:
        final own = slot.live;
        final least = own.leastPan(widget.plan.frame(slot.picture.ratio));
        if (_reduced) {
          own.pan.snap(own.pan.value.clamp(least, 0));
          return;
        }
        // It runs on and stops at an end; past one it comes back.
        own.pan.run(
          BouncingScrollSimulation(
            position: own.pan.value,
            velocity: v.dy,
            leadingExtent: least,
            trailingExtent: 0,
            spring: ImageSprings.place,
            tolerance: const Tolerance(distance: .1, velocity: 1),
          ),
          double.nan,
        );
      default:
        break;
    }
  }

  void _wheel(PointerSignalEvent event) {
    if (event is! PointerScrollEvent) return;
    final by = event.scrollDelta;
    final slot = _here;
    if (slot == null) return;
    GestureBinding.instance.pointerSignalResolver.register(event, (_) {
      if (by.dx.abs() > by.dy.abs()) {
        if (!_several) return;
        // One flick of a trackpad is one picture.
        if (event.timeStamp - _wheeled > _wheelRest) _turn(_state.at + by.dx.sign.toInt());
        _wheeled = event.timeStamp;
      } else {
        final own = slot.live;
        own.pan.snap((own.pan.value - by.dy).clamp(own.leastPan(widget.plan.frame(slot.picture.ratio)), 0));
      }
    });
  }

  KeyEventResult _key(FocusNode _, KeyEvent event) {
    final by = switch (event.logicalKey) {
      LogicalKeyboardKey.arrowLeft => -1,
      LogicalKeyboardKey.arrowRight => 1,
      _ => 0,
    };
    if (by == 0 || !_several) return KeyEventResult.ignored;
    if (event is KeyDownEvent) _turn(_state.at + by);
    return KeyEventResult.handled;
  }

  @override
  Widget build(BuildContext context) {
    final live = widget.live;
    final space = widget.space;
    // Beside the list they stop short of it.
    final beside = space.sideBySide && !widget.plan.folds;
    final stage = Focus(
      canRequestFocus: _several,
      skipTraversal: !_several,
      onKeyEvent: _key,
      onFocusChange: (v) => setState(() => _focused = v),
      child: Listener(
        onPointerDown: (e) {
          _fingers.add(e.pointer);
          if (_fingers.length > 1) return;
          _down = e.localPosition;
          _pinched = false;
        },
        onPointerUp: (e) => _fingers.remove(e.pointer),
        onPointerCancel: (e) => _fingers.remove(e.pointer),
        onPointerPanZoomStart: (e) {
          _down = null;
          _pinched = false;
        },
        onPointerSignal: _wheel,
        // One finger is a drag as soon as anywhere else: the recognizer of two waits twice as long by itself.
        child: MediaQuery(
          data: MediaQuery.of(context).copyWith(gestureSettings: const DeviceGestureSettings(touchSlop: 9)),
          child: Builder(
            builder: (context) => GestureDetector(
              behavior: HitTestBehavior.opaque,
              excludeFromSemantics: true,
              onTapUp: (d) => _tap(d.localPosition),
              onScaleStart: _start,
              onScaleUpdate: _update,
              onScaleEnd: _end,
              child: AnimatedBuilder(
                animation: _at.animation,
                builder: (context, _) => Stack(
                  clipBehavior: beside ? Clip.hardEdge : Clip.none,
                  children: [
                    for (final slot in _slots)
                      if (slot.leaving ||
                          slot.picture.id == _state.picture?.id ||
                          (slot.live.place.value - _at.value).abs() < 1)
                        KeyedSubtree(key: ObjectKey(slot), child: _pictureOf(slot)),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
    return Stack(
      children: [
        LiveAt(
          live: live,
          rect: () => Rect.fromLTWH(0, live.top, beside ? live.columnLeft - _stageAir : space.width, live.height),
          child: stage,
        ),
        if (_several)
          LiveAt(
            live: live,
            rect: () =>
                Rect.fromCenter(center: Offset(live.middle, live.dotsY), width: _dotsMost * _dotStep, height: _dotStep),
            child: ExcludeSemantics(
              child: CustomPaint(
                painter: _DotsPainter(_state.pictures.length, _at.animation, Theme.of(context).colorScheme),
              ),
            ),
          ),
      ],
    );
  }

  Widget _pictureOf(_Slot slot) {
    final current = !slot.leaving && slot.picture.id == _state.picture?.id;
    final asLeft = slot.seen;
    if (current) slot.seen = true;
    return LiveAt(
      live: Listenable.merge([widget.live, slot.live, _at.animation]),
      rect: () => _corners(slot) & Size(slot.live.width.value, slot.live.height.value),
      child: _Picture(
        state: _state,
        picture: slot.picture,
        live: slot.live,
        frame: widget.plan.frame(slot.picture.ratio),
        current: current,
        asLeft: asLeft,
        ringed: _focused && current,
        big: widget.big,
        grows: widget.plan.growsFor(slot.picture.ratio),
        away: () => slot.live.place.value - _at.value,
        moves: _at.animation,
        // Where the page is wider than the picture, the one beside it is let go rather than cut off.
        fades: widget.space.wide,
        spots: _spots(slot),
        onTurn: _turn,
        onBig: widget.onBig,
        onPick: widget.onPick,
      ),
    );
  }
}

class _Picture extends StatefulWidget {
  const _Picture({
    required this.state,
    required this.picture,
    required this.live,
    required this.frame,
    required this.current,
    required this.asLeft,
    required this.ringed,
    required this.big,
    required this.grows,
    required this.away,
    required this.moves,
    required this.fades,
    required this.spots,
    required this.onTurn,
    required this.onBig,
    required this.onPick,
  });

  final InboxImageScreenState state;
  final ImagePictureUi picture;
  final LivePicture live;
  final PictureFrame frame;
  final bool current;
  final bool asLeft;
  final bool ringed;
  final bool big;
  final bool grows;
  final double Function() away;
  final Listenable moves;
  final bool fades;
  final List<WordSpot> spots;
  final ValueChanged<int> onTurn;
  final ValueChanged<double> onBig;
  final void Function(Set<int> words, {required bool on}) onPick;

  @override
  State<_Picture> createState() => _PictureState();
}

class _PictureState extends State<_Picture> {
  late final bool _asLeft = widget.asLeft;

  /// The marks that have drawn themselves: one marked since comes at once.
  late final _marked = <String>{
    if (_asLeft)
      for (final s in widget.state.songs) s.key,
  };

  /// Read once as large as it is first shown, and again only if it is shown larger, or made larger by hand.
  int _read = 0;

  @override
  Widget build(BuildContext context) {
    final state = widget.state;
    final picture = widget.picture;
    final own = widget.live;
    final scheme = Theme.of(context).colorScheme;
    final s = InboxImageStrings.of(context);
    final several = state.pictures.length > 1;
    final place = several ? s.place(state.at + 1, state.pictures.length) : null;
    final said = [?place, ?_status(s)].join(', ');
    final zoomed = own.zoom.value > 1.01;
    final px = widget.frame.width * MediaQuery.devicePixelRatioOf(context);
    final wanted = inboxDecodeWidth(zoomed ? math.min(px * 3, math.max(px, picture.width.toDouble())) : px);
    _read = math.max(_read, wanted);
    final marks = marksOn(picture, state.songs);
    final ratio = widget.frame.imageHeight / math.max(1, widget.frame.width);
    final inner = Stack(
      fit: StackFit.expand,
      children: [
        Image.file(
          File(picture.filePath),
          fit: BoxFit.fill,
          cacheWidth: _read,
          gaplessPlayback: true,
          excludeFromSemantics: true,
          errorBuilder: (_, _, _) => Center(child: Icon(YoinSymbols.image, color: scheme.onSurfaceVariant)),
        ),
        if (picture.width > 0) ...[
          if (picture.reading.working && !ImageSprings.reducedIn(context)) _ReadingLight(picture, own),
          for (final (i, song) in state.songs.indexed)
            if (marks.where((m) => m.key == song.key).firstOrNull case final mark?)
              _SongMark(
                key: ValueKey(song.key),
                song: song,
                mark: mark,
                width: picture.width,
                drawn: _asLeft && _marked.contains(song.key),
                // Put right, a song's own words are what is lit; while more are chosen, those on the list keep theirs.
                shown: state.mode != ImageMode.fix,
                playing: state.nowKey == song.key && state.mode != ImageMode.fix,
                // One after the other, as the page opens; one marked since comes at once.
                wait: _marked.contains(song.key) ? 0 : .3 + i * .06,
                onMarked: () => _marked.add(song.key),
              ),
          _Words(
            state: state,
            picture: picture,
            current: widget.current,
            spots: widget.spots,
            asLeft: _asLeft,
            onPick: widget.onPick,
          ),
        ],
      ],
    );
    final window = Semantics(
      container: true,
      explicitChildNodes: true,
      image: true,
      liveRegion: true,
      label: pictureName(s, screenshot: picture.screenshot, appName: picture.appName),
      value: said,
      onTapHint: widget.big ? s.shrink : s.enlarge,
      onTap: widget.grows && state.mode == ImageMode.songs && !state.busy ? () => widget.onBig(.5) : null,
      customSemanticsActions: place == null
          ? null
          : {
              if (state.at < state.pictures.length - 1)
                CustomSemanticsAction(label: s.next): () => widget.onTurn(state.at + 1),
              if (state.at > 0) CustomSemanticsAction(label: s.previous): () => widget.onTurn(state.at - 1),
            },
      child: ClipRRect(
        borderRadius: BorderRadius.circular(_corner),
        child: ColoredBox(
          color: scheme.surfaceContainerHigh,
          child: DecoratedBox(
            position: DecorationPosition.foreground,
            decoration: BoxDecoration(
              borderRadius: BorderRadius.circular(_corner),
              border: widget.ringed ? Border.all(color: scheme.primary, width: 3) : null,
            ),
            child: Stack(
              children: [
                LiveAt(
                  live: own,
                  rect: () => Rect.fromLTWH(own.shift.value, own.pan.value, own.width.value, own.width.value * ratio),
                  child: AnimatedBuilder(
                    animation: own.zoom.animation,
                    child: inner,
                    builder: (context, child) =>
                        Transform.scale(scale: own.zoom.value, alignment: Alignment.topLeft, child: child),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
    return ExcludeSemantics(
      excluding: !widget.current,
      child: AnimatedBuilder(
        animation: Listenable.merge([own.shown.animation, widget.moves]),
        child: window,
        builder: (context, child) {
          final v = own.shown.value;
          return Opacity(
            opacity: step(0, .8, v) * (widget.fades ? 1 - step(.2, 1, widget.away().abs()) : 1),
            child: Transform.scale(scale: mix(.86, 1, v), child: child),
          );
        },
      ),
    );
  }

  /// What there is to know of a picture no song was found in, for whoever can't see it.
  String? _status(InboxImageStrings s) {
    if (widget.state.found.any((x) => x.places.containsKey(widget.picture.id))) return null;
    return switch (widget.picture.reading) {
      InboxImageReading.reading => s.reading,
      InboxImageReading.looking => s.looking,
      InboxImageReading.noText => s.noWords,
      InboxImageReading.notRead => s.unread,
      InboxImageReading.unreached => s.unlooked,
      InboxImageReading.done => s.noneBody,
    };
  }
}

/// A song's name, as if a marker in its cover's colour had gone over it; fuller while it plays, a line under it while
/// it isn't sure or not there.
class _SongMark extends StatefulWidget {
  const _SongMark({
    super.key,
    required this.song,
    required this.mark,
    required this.width,
    required this.drawn,
    required this.shown,
    required this.playing,
    required this.wait,
    required this.onMarked,
  });

  final ImageSongUi song;
  final NameMark mark;
  final int width;
  final bool drawn;
  final bool shown;
  final bool playing;
  final double wait;
  final VoidCallback onMarked;

  @override
  State<_SongMark> createState() => _SongMarkState();
}

class _SongMarkState extends State<_SongMark> with TickerProviderStateMixin {
  late final Moving _way = Moving(this, widget.drawn && widget.shown ? 1 : 0);
  late final Moving _full = Moving(this, widget.playing ? 1 : 0);
  late final Moving _sure = Moving(this, _isSure ? 1 : 0);
  late final _moves = Listenable.merge([_way.animation, _full.animation, _sure.animation]);
  Color? _cover;
  String? _asked;
  bool _begun = false;

  bool get _isSure => widget.song.found || widget.song.state == ImageSongState.looking;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (!_begun) {
      _begun = true;
      _show(widget.wait);
    }
    _askColor();
  }

  void _show([double wait = 0]) => _way
      .to(
        widget.shown ? 1 : 0,
        widget.shown ? ImageSprings.place : ImageSprings.close,
        reduced: ImageSprings.reducedIn(context),
        wait: widget.shown ? wait : 0,
      )
      .then((_) => widget.onMarked());

  void _askColor() {
    final url = widget.song.coverUrl;
    if (url == _asked) return;
    _asked = url;
    if (url == null) {
      _cover = null;
      return;
    }
    _cover = CoverPaletteCache.instance.peek(url)?.accent ?? _cover;
    CoverPaletteCache.instance.colorsFor(url, artworkImageProvider(url, cacheWidth: 160)).then((colors) {
      if (mounted && _asked == url && colors != null) setState(() => _cover = colors.accent);
    });
  }

  @override
  void didUpdateWidget(_SongMark old) {
    super.didUpdateWidget(old);
    final reduced = ImageSprings.reducedIn(context);
    if (old.shown != widget.shown) _show();
    _full.to(widget.playing ? 1 : 0, ImageSprings.fade, reduced: reduced);
    _sure.to(_isSure ? 1 : 0, ImageSprings.close, reduced: reduced);
    _askColor();
  }

  @override
  void dispose() {
    _way.dispose();
    _full.dispose();
    _sure.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => SprungColor(
    // Before there is a cover it keeps the colour its words were chosen in.
    color: _cover ?? onPicture(Theme.of(context).colorScheme),
    builder: (context, color) =>
        CustomPaint(painter: _MarkerPainter(widget.mark, widget.width, color, _way, _full, _sure, _moves)),
  );
}

class _MarkerPainter extends CustomPainter {
  _MarkerPainter(this.mark, this.width, this.color, this.way, this.full, this.sure, Listenable moves)
    : super(repaint: moves);

  final NameMark mark;
  final int width;
  final Color color;
  final Moving way;
  final Moving full;
  final Moving sure;

  @override
  void paint(Canvas canvas, Size size) {
    final v = way.value;
    if (v <= 0) return;
    final scale = size.width / width;
    final on = sure.share;
    final there = step(0, .1, v);
    final now = full.share;
    for (final place in mark.boxes) {
      final box = place.rect;
      final whole = box.height * scale;
      const line = 3.0;
      final high = line + (whole - line) * on;
      void stroke(double alpha, BlendMode blend) => paintTilted(
        canvas,
        Rect.fromLTWH(box.left * scale, box.bottom * scale - high, box.width * scale * v, high),
        box.center * scale,
        place.tilt,
        math.min(high / 2, whole * .27),
        Paint()
          ..color = color.withValues(alpha: (alpha * there).clamp(0, 1))
          ..blendMode = blend,
      );
      if (on < 1) stroke(.9 * (1 - on), BlendMode.srcOver);
      // Ink on paper: the words stay as dark as they are; on a dark screenshot it is light that is added.
      stroke(mix(.42, .85, now) * on, BlendMode.multiply);
      stroke(mix(.26, .32, now) * on, BlendMode.screen);
    }
  }

  @override
  bool shouldRepaint(_MarkerPainter old) => old.mark != mark || old.color != color || old.width != width;
}

/// [rect] round its corners, turned [tilt] degrees about [middle].
void paintTilted(Canvas canvas, Rect rect, Offset middle, double tilt, double corner, Paint paint) {
  if (rect.width <= 0 || rect.height <= 0) return;
  final shape = RRect.fromRectAndRadius(rect, Radius.circular(corner));
  if (tilt == 0) {
    canvas.drawRRect(shape, paint);
    return;
  }
  canvas
    ..save()
    ..translate(middle.dx, middle.dy)
    ..rotate(tilt * math.pi / 180)
    ..translate(-middle.dx, -middle.dy)
    ..drawRRect(shape, paint)
    ..restore();
}

void _chip(Canvas canvas, WordSpot spot, double scale, Color color, double alpha) {
  if (alpha <= .004) return;
  // As the marker's: ink on a light picture, light on a dark one.
  for (final blend in const [BlendMode.multiply, BlendMode.screen]) {
    paintTilted(
      canvas,
      Rect.fromLTWH(spot.box.left * scale, spot.box.top * scale, spot.box.width * scale, spot.box.height * scale),
      spot.box.center * scale,
      spot.tilt,
      spot.corner * scale,
      Paint()
        ..color = color.withValues(alpha: (blend == BlendMode.screen ? alpha * .6 : alpha).clamp(0, 1))
        ..blendMode = blend,
    );
  }
}

/// The words, to be picked: each a place of its own for a screen reader, drawn together.
class _Words extends StatefulWidget {
  const _Words({
    required this.state,
    required this.picture,
    required this.current,
    required this.spots,
    required this.asLeft,
    required this.onPick,
  });

  final InboxImageScreenState state;
  final ImagePictureUi picture;
  final bool current;
  final List<WordSpot> spots;

  /// They were there when it was turned away from.
  final bool asLeft;
  final void Function(Set<int> words, {required bool on}) onPick;

  @override
  State<_Words> createState() => _WordsState();
}

class _WordsState extends State<_Words> with TickerProviderStateMixin {
  late final Moving _there = Moving(this, widget.asLeft && widget.spots.isNotEmpty ? 1 : 0);
  final _glow = <int, Moving>{};
  final _stir = _Beat();
  late List<WordSpot> _held = widget.spots;
  Set<int> _covered = const {};
  bool _begun = false;

  Set<int> get _picked {
    final words = widget.state.words;
    return (widget.current ? words?.picked : words?.beside[widget.picture.id]?.picked) ?? const {};
  }

  @override
  void initState() {
    super.initState();
    _there.animation.addListener(_stir.beat);
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_begun) return;
    _begun = true;
    _sync();
  }

  @override
  void didUpdateWidget(_Words old) {
    super.didUpdateWidget(old);
    _sync();
  }

  void _sync() {
    final reduced = ImageSprings.reducedIn(context);
    final spots = widget.spots;
    if (spots.isNotEmpty) {
      if (!identical(_held, spots)) _drop();
      _held = spots;
    }
    // On their way out they are still what they were.
    _there.to(spots.isEmpty ? 0 : 1, ImageSprings.close, reduced: reduced).then((there) {
      if (there && mounted && widget.spots.isEmpty && _held.isNotEmpty) setState(() => _held = const []);
    });
    final tiles = widget.current ? widget.state.words?.tiles : widget.state.words?.beside[widget.picture.id]?.tiles;
    // The words of a song on the list have its mark.
    _covered = widget.state.mode != ImageMode.words || tiles == null
        ? const {}
        : tilesIn(widget.picture.lines, tiles, [
            for (final song in widget.state.songs)
              if (song.places[widget.picture.id] case final places?) ...spansOf(widget.picture.lines, places),
          ]);
    final picked = _picked;
    for (final i in {...picked, ..._glow.keys}) {
      final value = _glow[i] ??= Moving(this, 0)..animation.addListener(_stir.beat);
      value.to(picked.contains(i) ? 1 : 0, ImageSprings.close, reduced: reduced);
    }
  }

  void _drop() {
    for (final g in _glow.values) {
      g.dispose();
    }
    _glow.clear();
  }

  @override
  void dispose() {
    _drop();
    _there.dispose();
    _stir.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final spots = widget.spots.isEmpty ? _held : widget.spots;
    if (spots.isEmpty) return const SizedBox.shrink();
    final picked = _picked;
    final color = onPicture(Theme.of(context).colorScheme);
    final paint = CustomPaint(
      painter: _ChipsPainter(spots, widget.picture.width, color, _there, _glow, _covered, _stir),
    );
    if (widget.spots.isEmpty || !widget.current) return ExcludeSemantics(child: paint);
    return Stack(
      fit: StackFit.expand,
      children: [
        paint,
        LayoutBuilder(
          builder: (context, c) {
            final scale = c.maxWidth / widget.picture.width;
            return Stack(
              children: [
                for (final spot in spots)
                  Positioned(
                    left: spot.box.left * scale,
                    top: spot.box.top * scale,
                    width: spot.box.width * scale,
                    height: spot.box.height * scale,
                    child: Semantics(
                      container: true,
                      label: spot.text,
                      checked: picked.contains(spot.index),
                      onTap: () => widget.onPick({spot.index}, on: !picked.contains(spot.index)),
                      child: const SizedBox.expand(),
                    ),
                  ),
              ],
            );
          },
        ),
      ],
    );
  }
}

class _Beat extends ChangeNotifier {
  void beat() => notifyListeners();
}

class _ChipsPainter extends CustomPainter {
  _ChipsPainter(this.spots, this.width, this.color, this.there, this.glow, this.covered, Listenable moves)
    : super(repaint: moves);

  final List<WordSpot> spots;
  final int width;
  final Color color;
  final Moving there;
  final Map<int, Moving> glow;
  final Set<int> covered;

  @override
  void paint(Canvas canvas, Size size) {
    final scale = size.width / width;
    for (final spot in spots) {
      final on = glow[spot.index]?.share ?? 0;
      final rest = covered.contains(spot.index) ? 0.0 : .16;
      _chip(canvas, spot, scale, color, (rest + (.5 - rest) * on) * there.share);
    }
  }

  @override
  bool shouldRepaint(_ChipsPainter old) => true;
}

/// While it is read a light goes down over it; the words, once they are known, light up as it passes.
class _ReadingLight extends StatefulWidget {
  const _ReadingLight(this.picture, this.live);

  final ImagePictureUi picture;
  final LivePicture live;

  @override
  State<_ReadingLight> createState() => _ReadingLightState();
}

class _ReadingLightState extends State<_ReadingLight> with SingleTickerProviderStateMixin {
  /// A round is a little more than one way down.
  static const _round = 1.3;
  late final _at = AnimationController(vsync: this, duration: const Duration(milliseconds: 1238))..repeat();

  @override
  void dispose() {
    _at.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => CustomPaint(
    painter: _LightPainter(
      _at,
      widget.live,
      widget.picture.width,
      widget.picture.lines.isEmpty
          ? const []
          : wordSpots(widget.picture.lines, WordTiles.words(widget.picture.text ?? '')),
      onPicture(Theme.of(context).colorScheme),
    ),
  );
}

class _LightPainter extends CustomPainter {
  _LightPainter(this.at, this.live, this.width, this.words, this.color) : super(repaint: at);

  final Animation<double> at;
  final LivePicture live;
  final int width;
  final List<WordSpot> words;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final y = at.value * _ReadingLightState._round * (live.height.value + 60) - live.pan.value - 30;
    const reach = 46.0;
    if (words.isEmpty) {
      final rect = Rect.fromLTRB(0, y - reach, size.width, y + reach);
      canvas.drawRect(
        rect,
        Paint()
          ..shader = LinearGradient(
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
            colors: [color.withValues(alpha: 0), color.withValues(alpha: .26), color.withValues(alpha: 0)],
          ).createShader(rect),
      );
      return;
    }
    final scale = size.width / width;
    for (final spot in words) {
      _chip(canvas, spot, scale, color, .5 * math.max(0, 1 - (spot.box.center.dy * scale - y).abs() / reach));
    }
  }

  @override
  bool shouldRepaint(_LightPainter old) => true;
}

const int _dotsMost = 9;
const double _dotStep = 12;
const double _dot = 6;
const double _dotLong = 8;

/// Where one is among the pictures: a dot for each, the one in view a little longer. Many of them go by at the ends.
class _DotsPainter extends CustomPainter {
  _DotsPainter(this.count, this.at, this.scheme) : super(repaint: at);

  final int count;
  final Animation<double> at;
  final ColorScheme scheme;

  @override
  void paint(Canvas canvas, Size size) {
    final on = scheme.onSurfaceVariant;
    final rest = on.withValues(alpha: .32);
    final now = at.value.clamp(0.0, count - 1.0);
    final half = (math.min(count, _dotsMost) - 1) / 2;
    final middle = now.clamp(half, count - 1 - half);
    for (var i = 0; i < count; i++) {
      final away = (i - middle).abs();
      // The last ones in sight are smaller while there are more beyond them.
      final large = count <= _dotsMost ? 1.0 : (half + 1 - away).clamp(0.0, 1.0);
      if (large <= 0) continue;
      final lit = (1 - (i - now).abs()).clamp(0.0, 1.0);
      // The longer one pushes those after it on.
      final pushed = _dotLong * ((now - i).clamp(-1.0, 1.0) / -2);
      final x = size.width / 2 + (i - middle) * _dotStep + pushed;
      final high = _dot * (.5 + .5 * large);
      canvas.drawRRect(
        RRect.fromRectAndRadius(
          Rect.fromCenter(center: Offset(x, size.height / 2), width: high + _dotLong * lit, height: high),
          Radius.circular(high / 2),
        ),
        Paint()..color = Color.lerp(rest, on, lit)!,
      );
    }
  }

  @override
  bool shouldRepaint(_DotsPainter old) => old.count != count || old.scheme != scheme;
}
