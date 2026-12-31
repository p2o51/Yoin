/// The keys under an opened Inbox picture (YOI-226; Android
/// InboxImageTools.kt, InboxImageDropping.kt): 分词, the picture to another app and ⋯.
library;

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import 'inbox_image_live.dart';
import 'inbox_image_model.dart';
import 'inbox_image_parts.dart';
import 'inbox_image_plan.dart';
import 'inbox_image_state.dart';

const double _gap = 4;

/// The other app's key has the longer name.
const double _elsewherePart = .56;
const double _stackedFrom = 1.3;
const double _give = 10;

/// How the keys under the picture lie: one row; or, where the type is too large for that, the second key under the first.
@immutable
final class ImageToolsLook {
  const ImageToolsLook({required this.key, required this.stacked});

  factory ImageToolsLook.of(BuildContext context, {required bool narrow}) => ImageToolsLook(
    key: math.max(56, lineOf(context, Theme.of(context).textTheme.titleMedium) + 24),
    stacked: narrow && MediaQuery.textScalerOf(context).scale(10) / 10 > _stackedFrom,
  );

  final double key;
  final bool stacked;

  double get height => stacked ? 2 * key + _gap : key;
}

/// 分词, the picture to another app and ⋯. While words are chosen the first is the field they come into and the second ↓,
/// which sends them to the list ([beside]: it is at the end side, and so does the arrow point); while one song is put
/// right, its words and the way back. The keys turn into each other where they are, and ⋯ stays.
///
/// [fieldWidth] is told how wide the field is, for what falls out of it.
class ImageTools extends StatefulWidget {
  const ImageTools({
    super.key,
    required this.state,
    required this.live,
    required this.look,
    required this.beside,
    required this.more,
    required this.model,
    required this.onElsewhere,
    required this.onMore,
    required this.fieldWidth,
  });

  final InboxImageScreenState state;
  final LivePlan live;
  final ImageToolsLook look;
  final bool beside;

  /// The menu is out of its key.
  final bool more;
  final InboxImageModel model;
  final VoidCallback onElsewhere;
  final VoidCallback onMore;
  final ValueChanged<double> fieldWidth;

  @override
  State<ImageTools> createState() => _ImageToolsState();
}

class _ImageToolsState extends State<ImageTools> with TickerProviderStateMixin {
  late final Moving _there = Moving(this, 0);
  late final Moving _field = Moving(this, _typing ? 1 : 0);

  /// How wide the second key is.
  late final Moving _second = Moving(this, _secondWidth);
  final _press = [for (var i = 0; i < 3; i++) ValueNotifier<double>(0)];
  late final _moves = Listenable.merge([_there.animation, _field.animation, _second.animation, ..._press]);

  /// A picture without words: the name is typed, so the field is ready for it.
  bool _type = false;
  bool _fixing = false;
  bool _begun = false;

  InboxImageScreenState get _state => widget.state;
  bool get _typing => _state.words != null;
  bool get _up => !_state.busy && _state.mode != ImageMode.playlists;
  bool get _wordless => _state.picture?.wordless ?? true;

  double get _secondWidth {
    final key = widget.look.key;
    if (widget.look.stacked) return 0;
    return switch (_state.mode) {
      ImageMode.words => key * 1.7,
      ImageMode.fix => key,
      _ => (widget.live.toolsGoal - key - 2 * _gap - (_wordless ? key : 0)) * (_wordless ? 1 : _elsewherePart),
    };
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_begun) return;
    _begun = true;
    _go();
  }

  @override
  void didUpdateWidget(ImageTools old) {
    super.didUpdateWidget(old);
    _go();
  }

  void _go() {
    final reduced = ImageSprings.reducedIn(context);
    if (_typing) _fixing = _state.mode == ImageMode.fix;
    _there.to(_up ? 1 : 0, _up ? ImageSprings.quick : ImageSprings.close, reduced: reduced);
    _field.to(_typing ? 1 : 0, ImageSprings.close, reduced: reduced);
    _second.to(_secondWidth, ImageSprings.place, reduced: reduced);
  }

  @override
  void dispose() {
    for (final m in [_there, _field, _second]) {
      m.dispose();
    }
    for (final p in _press) {
      p.dispose();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final live = widget.live;
    final scheme = Theme.of(context).colorScheme;
    final s = widget.model.wording.image;
    final mode = _state.mode;
    final lead = leadingTool(_state);
    final full = _state.words?.query.trim().isNotEmpty ?? false;
    final quiet = imageQuiet(scheme);
    final secondFilled = mode == ImageMode.words && full || lead == ImageTool.elsewhere;
    final secondInk = secondFilled ? scheme.onPrimary : scheme.onSurface;
    return LiveAt(
      live: live,
      rect: () => Rect.fromLTWH(live.toolsLeft, live.toolsTop, live.toolsWidth, live.toolsHeight),
      child: IgnorePointer(
        ignoring: !_up,
        child: ExcludeSemantics(
          excluding: !_up,
          child: ExcludeFocus(
            excluding: !_up,
            child: LayoutBuilder(
              builder: (context, size) => AnimatedBuilder(
                animation: _moves,
                builder: (context, _) {
                  final there = math.max(0.0, _there.value);
                  if (!_up && there < .01) return const SizedBox.shrink();
                  final look = widget.look;
                  final whole = size.maxWidth;
                  // A pressed key takes a little of its neighbour.
                  final p = [for (final v in _press) v.value.clamp(0.0, 1.0)];
                  final high = look.stacked ? math.max(0.0, (size.maxHeight - _gap) / 2) : size.maxHeight;
                  final end = math.max(0.0, look.key + _give * (p[2] - (look.stacked ? p[0] : math.max(p[0], p[1]))));
                  final b = look.stacked ? whole : math.max(0.0, _second.value + _give * (p[1] - p[0]));
                  final a = math.max(0.0, look.stacked ? whole - end - _gap : whole - end - b - 2 * _gap);
                  widget.fieldWidth(a);
                  final field = _field.value;
                  final keys = field < .99, fields = _typing || field > .01;
                  final keysIn = 1 - step(0, .6, field), fieldIn = step(.4, 1, field);
                  return Opacity(
                    opacity: there.clamp(0.0, 1.0),
                    child: Transform.scale(
                      scale: .9 + .1 * there,
                      child: Stack(
                        children: [
                          PositionedDirectional(
                            start: 0,
                            top: 0,
                            width: a,
                            height: high,
                            child: _Ground(
                              color: _typing
                                  ? scheme.surfaceContainerHighest
                                  : lead == ImageTool.words
                                  ? scheme.primary
                                  : quiet,
                              corners: keyCorners(context, first: true, last: false, press: p[0]),
                              children: [
                                if (keys)
                                  _ToolKey(
                                    key: const ValueKey('words'),
                                    mark: _wordless ? const ImageMark(YoinSymbols.edit) : ImageMark.words,
                                    word: _wordless ? null : s.toolsWords,
                                    label: _wordless ? s.typeName : s.toolsWords,
                                    ink: lead == ImageTool.words ? scheme.onPrimary : scheme.onSurface,
                                    shown: keysIn,
                                    press: _press[0],
                                    onTap: _typing
                                        ? null
                                        : () {
                                            _type = _wordless;
                                            widget.model.openWords();
                                          },
                                  ),
                                if (fields)
                                  _WordsField(
                                    key: const ValueKey('field'),
                                    state: _state,
                                    shown: fieldIn,
                                    enabled: _typing,
                                    type: _type,
                                    onTyping: () => _type = false,
                                    model: widget.model,
                                  ),
                              ],
                            ),
                          ),
                          PositionedDirectional(
                            start: look.stacked ? 0 : a + _gap,
                            top: look.stacked ? high + _gap : 0,
                            width: b,
                            height: high,
                            child: _Ground(
                              color: secondFilled ? scheme.primary : quiet,
                              corners: keyCorners(context, first: look.stacked, last: look.stacked, press: p[1]),
                              children: [
                                if (keys)
                                  _ToolKey(
                                    key: const ValueKey('elsewhere'),
                                    // No Google Lens on HarmonyOS: the share sheet, where an app that looks at pictures can take it.
                                    mark: const ImageMark(YoinSymbols.camera),
                                    word: s.toolsLensKey,
                                    label: s.toolsLens,
                                    ink: secondInk,
                                    shown: keysIn,
                                    press: _press[1],
                                    onTap: _typing ? null : widget.onElsewhere,
                                  ),
                                if (fields)
                                  _ToolKey(
                                    key: const ValueKey('send'),
                                    mark: _fixing
                                        ? const ImageMark(YoinSymbols.close)
                                        : widget.beside
                                        ? ImageMark.next
                                        : ImageMark.down,
                                    label: _fixing ? widget.model.wording.component.playlistCancel : s.addToList,
                                    ink: secondInk,
                                    shown: fieldIn,
                                    press: _press[1],
                                    onTap: _typing && (_fixing || full)
                                        ? (_fixing ? widget.model.showSongs : widget.model.drop)
                                        : null,
                                  ),
                              ],
                            ),
                          ),
                          PositionedDirectional(
                            end: 0,
                            top: 0,
                            width: end,
                            height: high,
                            child: _Ground(
                              color: quiet,
                              corners: keyCorners(context, first: false, last: true, press: p[2]),
                              children: [
                                // The menu grows out of it, and is it while it is open.
                                _ToolKey(
                                  mark: const ImageMark(YoinSymbols.moreHorizontal),
                                  label: s.more,
                                  ink: scheme.onSurface,
                                  shown: 1,
                                  press: _press[2],
                                  onTap: widget.more ? null : widget.onMore,
                                ),
                              ],
                            ),
                          ),
                        ],
                      ),
                    ),
                  );
                },
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _Ground extends StatelessWidget {
  const _Ground({required this.color, required this.corners, required this.children});

  final Color color;
  final BorderRadius corners;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) => ClipRRect(
    borderRadius: corners,
    child: SprungColor(
      color: color,
      builder: (context, color) => ColoredBox(
        color: color,
        child: Stack(fit: StackFit.expand, children: children),
      ),
    ),
  );
}

class _ToolKey extends StatelessWidget {
  const _ToolKey({
    super.key,
    required this.mark,
    this.word,
    required this.label,
    required this.ink,
    required this.shown,
    required this.press,
    required this.onTap,
  });

  final ImageMark mark;
  final String? word;
  final String label;
  final Color ink;
  final double shown;
  final ValueNotifier<double> press;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => IgnorePointer(
    ignoring: shown < .5,
    child: ExcludeSemantics(
      excluding: shown < .5,
      child: Opacity(
        opacity: shown,
        child: ImageTap(
          label: label,
          onTap: onTap,
          onPress: (v) => press.value = v,
          builder: (context, _) => Padding(
            padding: const EdgeInsets.symmetric(horizontal: 8),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                PoppingMark(mark, color: ink),
                if (word case final word?) ...[
                  const SizedBox(width: 8),
                  Flexible(
                    child: Text(
                      word,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: Theme.of(context).textTheme.titleMedium?.copyWith(color: ink),
                    ),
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

/// The words chosen, or typed.
class _WordsField extends StatefulWidget {
  const _WordsField({
    super.key,
    required this.state,
    required this.shown,
    required this.enabled,
    required this.type,
    required this.onTyping,
    required this.model,
  });

  final InboxImageScreenState state;
  final double shown;
  final bool enabled;
  final bool type;
  final VoidCallback onTyping;
  final InboxImageModel model;

  @override
  State<_WordsField> createState() => _WordsFieldState();
}

class _WordsFieldState extends State<_WordsField> {
  late final _text = TextEditingController(text: widget.state.words?.query ?? '');
  final _focus = FocusNode();

  bool get _adding => widget.state.mode == ImageMode.words;

  @override
  void initState() {
    super.initState();
    if (!widget.type) return;
    widget.onTyping();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _focus.requestFocus();
    });
  }

  @override
  void didUpdateWidget(_WordsField old) {
    super.didUpdateWidget(old);
    // Not typed here: chosen on the picture, or gone to the list.
    final query = widget.state.words?.query;
    if (query != null && query != _text.text) {
      _text.value = TextEditingValue(
        text: query,
        selection: TextSelection.collapsed(offset: query.length),
      );
    }
    // Another song's words: they are looked for already, and the keyboard would come up over what they find.
    final other = old.state.words?.target != widget.state.words?.target;
    if (old.enabled && !widget.enabled || widget.enabled && other && !widget.type) _focus.unfocus();
  }

  @override
  void dispose() {
    _text.dispose();
    _focus.dispose();
    super.dispose();
  }

  void _submit(String _) {
    // One name after another can be typed: the keyboard stays.
    if (_adding) {
      widget.model.drop();
      _focus.requestFocus();
    } else {
      _focus.unfocus();
    }
  }

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final style = Theme.of(context).textTheme.titleMedium?.copyWith(color: scheme.onSurface);
    final s = widget.model.wording.image;
    final clears = _adding && _text.text.isNotEmpty;
    return IgnorePointer(
      ignoring: !widget.enabled,
      child: ExcludeSemantics(
        excluding: !widget.enabled,
        child: Opacity(
          opacity: widget.shown,
          child: Row(
            children: [
              Expanded(
                child: Padding(
                  padding: EdgeInsetsDirectional.only(start: 24, end: clears ? 0 : 16),
                  child: Semantics(
                    label: s.wordsChosen,
                    child: TextField(
                      controller: _text,
                      focusNode: _focus,
                      enabled: widget.enabled,
                      style: style,
                      cursorColor: scheme.primary,
                      textInputAction: _adding ? TextInputAction.done : TextInputAction.search,
                      decoration: const InputDecoration(
                        border: InputBorder.none,
                        enabledBorder: InputBorder.none,
                        focusedBorder: InputBorder.none,
                        disabledBorder: InputBorder.none,
                        filled: false,
                        isCollapsed: true,
                      ),
                      onChanged: (text) {
                        widget.model.setQuery(text);
                        setState(() {});
                      },
                      onSubmitted: _submit,
                      onEditingComplete: () {},
                    ),
                  ),
                ),
              ),
              Sprung.arrival(
                shown: clears,
                builder: (context, v, _) => !clears && v < .01
                    ? const SizedBox.shrink()
                    : Padding(
                        padding: const EdgeInsetsDirectional.only(end: 4),
                        child: Transform.scale(
                          scale: math.max(0, v),
                          child: SizedBox.square(
                            dimension: 48,
                            child: ImageTap(
                              label: s.selectNone,
                              onTap: clears ? () => widget.model.setQuery('') : null,
                              builder: (context, _) =>
                                  Icon(YoinSymbols.close, size: 20, color: scheme.onSurfaceVariant),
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

class _Drop {
  _Drop(TickerProvider vsync, this.words) : fall = Moving(vsync, 0);

  final String words;
  final Moving fall;
}

/// The songs sent off while words are chosen and the list is folded away: each falls into 完成, which counts it once it is
/// there ([count]) and gives a little under it ([stir]); one that was on the list already only does that.
class ImageDropping extends ChangeNotifier {
  ImageDropping(this._vsync, InboxImageScreenState state)
    : _count = state.added.length,
      _fell = state.dropped?.n ?? 0,
      _stirred = state.nudged?.n ?? 0,
      stir = Moving(_vsync, 0);

  final TickerProvider _vsync;
  final _air = <_Drop>[];
  int _count;
  int _fell;
  int _stirred;
  bool _gone = false;
  late InboxImageScreenState _state;
  bool _reduced = false;
  final Moving stir;

  int get count => _count;

  /// [folds]: the list is out of sight; else what is sent to it falls into it ([ImageFalling]).
  void go(InboxImageScreenState state, {required bool folds, required bool reduced}) {
    _state = state;
    _reduced = reduced;
    if (state.dropped case final beat? when beat.n > _fell) {
      _fell = beat.n;
      if (folds && !reduced) {
        final drop = _Drop(_vsync, beat.words);
        _air.add(drop);
        drop.fall.go(1, ImageSprings.place).then((_) {
          if (_gone) return;
          _air.remove(drop);
          notifyListeners();
          SchedulerBinding.instance.addPostFrameCallback((_) => drop.fall.dispose());
          _counts();
        });
      }
    }
    if (state.nudged case final beat? when beat.n > _stirred) {
      _stirred = beat.n;
      if (folds) _stirs();
    }
    _counts(told: false);
  }

  void _counts({bool told = true}) {
    final now = _state.added.length;
    // Once 完成 is pressed it goes as it is.
    if (_state.mode != ImageMode.words || _air.isNotEmpty || _count == now) return;
    final more = now > _count;
    _count = now;
    if (more) _stirs();
    if (told) notifyListeners();
  }

  void _stirs() {
    if (!_reduced) unawaited(stirOnce(stir));
  }

  @override
  void dispose() {
    _gone = true;
    for (final d in _air) {
      d.fall.dispose();
    }
    stir.dispose();
    super.dispose();
  }
}

/// The words in the air: out of the field they were in ([fieldWidth]), down behind the key that ends it.
class ImageDrops extends StatelessWidget {
  const ImageDrops({
    super.key,
    required this.dropping,
    required this.live,
    required this.fieldLeft,
    required this.fieldWidth,
  });

  final ImageDropping dropping;
  final LivePlan live;
  final double Function() fieldLeft;
  final double Function() fieldWidth;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return IgnorePointer(
      child: ExcludeSemantics(
        child: ListenableBuilder(
          listenable: dropping,
          builder: (context, _) => Stack(
            children: [
              for (final drop in dropping._air)
                LiveAt(
                  key: ObjectKey(drop),
                  live: Listenable.merge([live, drop.fall.animation]),
                  rect: () {
                    final v = drop.fall.value;
                    final field = fieldWidth();
                    return Rect.fromCenter(
                      center: Offset(
                        mix(fieldLeft() + field / 2, live.columnLeft + live.columnWidth / 2, v),
                        mix(live.toolsTop + live.toolsHeight / 2, live.barTop + imageBarHeight / 2, v),
                      ),
                      width: mix(field, math.min(field, live.columnWidth * .6), v),
                      height: mix(live.toolsHeight, imageBarHeight * .6, v),
                    );
                  },
                  child: DecoratedBox(
                    decoration: ShapeDecoration(color: scheme.surfaceContainerHighest, shape: const StadiumBorder()),
                    child: Center(
                      child: Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 24),
                        child: Text(
                          drop.words,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: Theme.of(context).textTheme.titleMedium?.copyWith(color: scheme.onSurface),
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
