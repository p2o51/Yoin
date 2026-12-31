/// The bar of an opened Inbox picture's page, under the thumb (YOI-226;
/// Android InboxImageBar.kt): its keys ([imageKeys]), the first the widest; the
/// field a new playlist's name is typed in; a loader while the picture is read.
library;

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../data/profile/profile.dart';
import '../../settings/account_identity.dart';
import 'inbox_image_live.dart';
import 'inbox_image_model.dart';
import 'inbox_image_parts.dart';
import 'inbox_image_plan.dart';
import 'inbox_image_state.dart';
import 'inbox_image_tools.dart';

const double _gap = 4;

/// Larger type may need two lines, and the number is among them then.
const double _oneLineTo = 1.3;
const double _firstKey = .04;
const double _nextKey = .036;

/// What a pressed key takes from the others.
const double _grow = 14;

class _Key {
  _Key(TickerProvider vsync, this.key, double left, double width)
    : left = Moving(vsync, left),
      width = Moving(vsync, width),
      there = Moving(vsync, 0);

  final ImageKey key;
  final Moving left;
  final Moving width;
  final Moving there;
  final press = ValueNotifier<double>(0);
  bool leaving = false;

  /// On its way out it is still what it was.
  late InboxImageScreenState state;
  bool first = true;
  bool last = true;

  void dispose() {
    for (final m in [left, width, there]) {
      m.dispose();
    }
    press.dispose();
  }
}

/// Where the bar's keys are, as shares of its width: each on its way to its place on its own.
class ImageBarKeys {
  final _slots = <_Key>[];

  /// The account key's place on the page: its panel grows out of it.
  Rect sourceRect(LivePlan live, {required bool rtl}) {
    final slot = _slots.where((s) => s.key == ImageKey.source).firstOrNull;
    if (slot == null) return Rect.zero;
    final whole = live.columnWidth;
    final w = slot.width.value * whole;
    final x = rtl ? whole - slot.left.value * whole - w : slot.left.value * whole;
    return Rect.fromLTWH(live.columnLeft + x, live.barTop, w, imageBarHeight);
  }
}

/// An account's emblem: its service large, its person small.
class ImageAccountEmblem extends StatelessWidget {
  const ImageAccountEmblem(this.profile, {super.key, required this.all, required this.ring, required this.size});

  final Profile profile;

  /// Every account: each has a shape of its own among them.
  final List<Profile> all;
  final Color ring;
  final double size;

  @override
  Widget build(BuildContext context) {
    final identity = ServiceIdentity.forProvider(profile.provider);
    return AccountAvatar(
      monogram: monogramOf(profile.displayName, identity.name),
      shapeIndex: assignAvatarShapes([for (final p in all) p.id])[profile.id] ?? 0,
      identity: identity,
      ringColor: ring,
      size: size,
    );
  }
}

class ImageBar extends StatefulWidget {
  const ImageBar({
    super.key,
    required this.state,
    required this.live,
    required this.keys,
    required this.dropping,
    required this.sourcesOpen,
    required this.model,
    required this.onSources,
  });

  final InboxImageScreenState state;
  final LivePlan live;
  final ImageBarKeys keys;
  final ImageDropping dropping;
  final bool sourcesOpen;
  final InboxImageModel model;
  final VoidCallback onSources;

  @override
  State<ImageBar> createState() => _ImageBarState();
}

class _ImageBarState extends State<ImageBar> with TickerProviderStateMixin {
  late final Moving _field = Moving(this, _naming ? 1 : 0);
  bool _begun = false;

  bool get _naming => widget.state.mode == ImageMode.playlists;
  List<_Key> get _slots => widget.keys._slots;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_begun) return;
    _begun = true;
    _sync();
  }

  @override
  void didUpdateWidget(ImageBar old) {
    super.didUpdateWidget(old);
    _sync();
  }

  void _sync() {
    final reduced = ImageSprings.reducedIn(context);
    _field.to(_naming ? 1 : 0, ImageSprings.place, reduced: reduced);
    final now = imageKeys(widget.state);
    final whole = math.max(1.0, widget.live.columnGoal);
    final here = {
      for (final s in _slots)
        if (!s.leaving) s.key: s,
    };
    final small = math.min(imageBarHeight, (whole - _gap * (now.length - 1)) / math.max(1, now.length)) / whole;
    final gap = _gap / whole;
    // Another set altogether: the ones before are gone before these come.
    final first = !now.any(here.containsKey);
    var x = 0.0;
    for (final (i, key) in now.indexed) {
      final w = i == 0 ? 1 - (now.length - 1) * (small + gap) : small;
      final at = x;
      x += w + gap;
      var slot = here[key];
      if (slot != null) {
        slot.left.to(at, ImageSprings.place, reduced: reduced);
        slot.width.to(w, ImageSprings.place, reduced: reduced);
      } else {
        slot = _Key(this, key, at, w);
        _slots.add(slot);
        slot.there.to(1, ImageSprings.place, reduced: reduced, wait: _firstKey + (first ? i : 0) * _nextKey);
      }
      slot
        ..state = widget.state
        ..first = i == 0
        ..last = i == now.length - 1;
    }
    for (final slot in here.values.where((s) => !now.contains(s.key))) {
      slot.leaving = true;
      unawaited(
        slot.there.to(0, ImageSprings.close, reduced: reduced).then((there) {
          if (!there || !mounted) return;
          _slots.remove(slot);
          SchedulerBinding.instance.addPostFrameCallback((_) => slot.dispose());
          if (SchedulerBinding.instance.schedulerPhase != SchedulerPhase.persistentCallbacks) setState(() {});
        }),
      );
    }
  }

  @override
  void dispose() {
    for (final s in _slots) {
      s.dispose();
    }
    _slots.clear();
    _field.dispose();
    super.dispose();
  }

  void _press(ImageKey key) {
    final model = widget.model;
    switch (key) {
      case ImageKey.play:
        unawaited(model.playAll());
      case ImageKey.source:
        widget.onSources();
      case ImageKey.saveAll:
        unawaited(model.saveAll());
      case ImageKey.toPlaylist:
        model.openPlaylists();
      case ImageKey.done:
        model.done();
    }
  }

  @override
  Widget build(BuildContext context) {
    final live = widget.live;
    final busy = widget.state.busy;
    return LiveAt(
      live: live,
      rect: () => Rect.fromLTWH(live.columnLeft, live.barTop, live.columnWidth, imageBarHeight),
      child: Stack(
        fit: StackFit.expand,
        children: [
          Sprung.arrival(
            shown: busy,
            from: 0,
            builder: (context, v, _) => !busy && v < .01
                ? const SizedBox.shrink()
                : Transform.scale(
                    scale: math.max(0, v),
                    child: const Center(child: ImageLoader(size: 44)),
                  ),
          ),
          LayoutBuilder(
            builder: (context, size) => AnimatedBuilder(
              animation: Listenable.merge([
                for (final s in _slots) ...[s.left.animation, s.width.animation, s.there.animation, s.press],
                widget.dropping,
                widget.dropping.stir.animation,
              ]),
              builder: (context, _) => _keys(context, size.maxWidth),
            ),
          ),
          AnimatedBuilder(
            animation: _field.animation,
            builder: (context, _) => _naming || _field.value > .01
                ? _BarField(
                    open: _field.value,
                    enabled: _naming,
                    canCreate: widget.state.playlists?.canCreate ?? _canCreate,
                    model: widget.model,
                  )
                : const SizedBox.shrink(),
          ),
        ],
      ),
    );
  }

  /// On its way out the field is still there.
  bool get _canCreate => true;

  Widget _keys(BuildContext context, double wide) {
    final n = _slots.where((s) => !s.leaving).length;
    final pressed = [for (final s in _slots) n < 2 ? 0.0 : s.press.value.clamp(0.0, 1.0)];
    final sum = pressed.fold(0.0, (a, b) => a + b);
    // A pressed key takes a little of the others, and those after it move on.
    var moved = 0.0;
    final placed = <(double, double)>[];
    for (final (i, slot) in _slots.indexed) {
      final by = n > 1 && !slot.leaving ? _grow * pressed[i] - _grow * (sum - pressed[i]) / (n - 1) : 0.0;
      placed.add((slot.left.value * wide + moved, math.max(0, slot.width.value * wide + by)));
      moved += by;
    }
    return Stack(
      children: [
        for (final (i, slot) in _slots.indexed)
          PositionedDirectional(
            key: ObjectKey(slot),
            start: placed[i].$1,
            width: placed[i].$2,
            top: 0,
            bottom: 0,
            child: _BarKey(
              slot: slot,
              added: slot.key == ImageKey.done ? widget.dropping.count : 0,
              stir: slot.key == ImageKey.done ? widget.dropping.stir.value : 0,
              open: widget.sourcesOpen && slot.key == ImageKey.source,
              model: widget.model,
              onTap: () => _press(slot.key),
            ),
          ),
      ],
    );
  }
}

/// [word]: said in words where there is room for them, as the first key.
typedef _Look = ({ImageMark mark, String label, String? word, String? said, bool live});

class _BarKey extends StatelessWidget {
  const _BarKey({
    required this.slot,
    required this.added,
    required this.stir,
    required this.open,
    required this.model,
    required this.onTap,
  });

  final _Key slot;
  final int added;
  final double stir;

  /// Its panel is out of it.
  final bool open;
  final InboxImageModel model;
  final VoidCallback onTap;

  _Look _look(InboxImageScreenState state) {
    final s = model.wording.image;
    _Look worded(IconData icon, String label) =>
        (mark: ImageMark(icon), label: label, word: label, said: null, live: true);
    return switch (slot.key) {
      ImageKey.play =>
        state.playing && state.fromHere
            ? worded(YoinSymbols.pauseFilled, s.pause)
            : worded(YoinSymbols.playFilled, s.playAll),
      ImageKey.source => (
        mark: const ImageMark(YoinSymbols.person),
        label: s.source,
        word: state.account?.profile.displayName,
        said: state.account?.profile.displayName,
        live: true,
      ),
      ImageKey.saveAll => (
        mark: ImageMark(state.allSaved ? YoinSymbols.libraryAdded : YoinSymbols.libraryAdd),
        label: s.saveAll,
        word: null,
        said: state.allSaved ? s.saved : null,
        live: !state.allSaved,
      ),
      ImageKey.toPlaylist => (
        mark: ImageMark(state.listed ? YoinSymbols.check : YoinSymbols.playlist),
        label: s.addAll,
        word: null,
        said: null,
        live: true,
      ),
      ImageKey.done => worded(YoinSymbols.check, added > 0 ? s.doneWith(added) : s.done),
    };
  }

  @override
  Widget build(BuildContext context) {
    final state = slot.state;
    final scheme = Theme.of(context).colorScheme;
    final look = _look(state);
    // While words are chosen it is ↓ that is wanted most; 完成 once there are none.
    final filled =
        slot.key == ImageKey.play || slot.key == ImageKey.done && (state.words?.query.trim().isEmpty ?? true);
    final ink = filled
        ? scheme.onPrimary
        : slot.key == ImageKey.saveAll && state.allSaved || slot.key == ImageKey.toPlaylist && state.listed
        ? scheme.primary
        : scheme.onSurface;
    final v = slot.there.value;
    final account = state.account;
    final word = slot.first ? look.word : null;
    return IgnorePointer(
      ignoring: slot.leaving,
      child: ExcludeSemantics(
        excluding: slot.leaving,
        child: Opacity(
          opacity: step(.1, .7, v),
          child: Transform.scale(
            scale: mix(.6, 1, v) * (1 - .04 * stir),
            child: Semantics(
              // Said as the number goes up.
              liveRegion: added > 0,
              child: ImageTap(
                label: look.label,
                value: look.said,
                onTap: look.live && !slot.leaving ? onTap : null,
                onPress: (p) => slot.press.value = p,
                builder: (context, press) => ClipRRect(
                  borderRadius: keyCorners(context, first: slot.first, last: slot.last, press: press),
                  child: SprungColor(
                    color: filled ? scheme.primary : imageQuiet(scheme),
                    builder: (context, ground) => ColoredBox(
                      color: ground,
                      child: Padding(
                        padding: EdgeInsets.symmetric(horizontal: word != null ? 16 : 0),
                        child: Row(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            if (slot.key == ImageKey.source && account != null)
                              Sprung(
                                value: open ? 0 : 1,
                                up: ImageSprings.close,
                                builder: (context, out, child) => Opacity(opacity: out.clamp(0, 1), child: child),
                                child: ImageAccountEmblem(
                                  account.profile,
                                  all: [for (final a in state.sources) a.profile],
                                  ring: ground,
                                  size: 36,
                                ),
                              )
                            else
                              PoppingMark(look.mark, color: ink, size: 28),
                            if (word != null) ...[
                              const SizedBox(width: 8),
                              Flexible(
                                child: _CountedText(word, count: added, ink: ink),
                              ),
                            ],
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// [words], the number [count] in them stepping up where it stands.
class _CountedText extends StatelessWidget {
  const _CountedText(this.words, {required this.count, required this.ink});

  final String words;
  final int count;
  final Color ink;

  @override
  Widget build(BuildContext context) {
    final style = Theme.of(context).textTheme.titleMedium?.copyWith(color: ink);
    final one = MediaQuery.textScalerOf(context).scale(10) / 10 <= _oneLineTo;
    final at = count > 0 && one ? words.indexOf('$count') : -1;
    if (at < 0) return Text(words, style: style, maxLines: 2, overflow: TextOverflow.ellipsis);
    final reduced = ImageSprings.reducedIn(context);
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Text(words.substring(0, at), style: style, maxLines: 1),
        AnimatedSwitcher(
          duration: Duration(milliseconds: reduced ? 0 : 240),
          transitionBuilder: (child, way) => FadeTransition(
            opacity: way,
            child: SlideTransition(
              position: Tween(begin: Offset(0, child.key == ValueKey(count) ? .8 : -.8), end: Offset.zero).animate(way),
              child: child,
            ),
          ),
          child: Text('$count', key: ValueKey(count), style: style, maxLines: 1),
        ),
        Flexible(child: Text(words.substring(at + '$count'.length), style: style, maxLines: 1, softWrap: false)),
      ],
    );
  }
}

/// The bar as a field, grown from its middle: a new playlist's name; and the round key back to the songs.
class _BarField extends StatefulWidget {
  const _BarField({required this.open, required this.enabled, required this.canCreate, required this.model});

  final double open;
  final bool enabled;
  final bool canCreate;
  final InboxImageModel model;

  @override
  State<_BarField> createState() => _BarFieldState();
}

class _BarFieldState extends State<_BarField> {
  final _text = TextEditingController();
  final _focus = FocusNode();

  @override
  void didUpdateWidget(_BarField old) {
    super.didUpdateWidget(old);
    if (old.enabled && !widget.enabled) _focus.unfocus();
  }

  @override
  void dispose() {
    _text.dispose();
    _focus.dispose();
    super.dispose();
  }

  void _submit() {
    _focus.unfocus();
    final name = _text.text.trim();
    if (name.isEmpty) return;
    _text.clear();
    widget.model.newPlaylist(name);
  }

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final style = Theme.of(context).textTheme.bodyLarge;
    final words = widget.model.wording.component;
    final open = widget.open;
    const none = InputBorder.none;
    return IgnorePointer(
      ignoring: !widget.enabled,
      child: ExcludeSemantics(
        excluding: !widget.enabled,
        child: Row(
          children: [
            Expanded(
              child: !widget.canCreate
                  ? const SizedBox.shrink()
                  : LayoutBuilder(
                      builder: (context, size) => Center(
                        child: Opacity(
                          opacity: step(0, .3, open),
                          child: Container(
                            width: math.max(0, mix(size.maxHeight, size.maxWidth, open)),
                            height: size.maxHeight,
                            clipBehavior: Clip.antiAlias,
                            decoration: ShapeDecoration(
                              color: scheme.surfaceContainerHighest,
                              shape: const StadiumBorder(),
                            ),
                            child: OverflowBox(
                              minWidth: size.maxWidth,
                              maxWidth: size.maxWidth,
                              child: Opacity(
                                opacity: step(.4, .9, open),
                                child: Row(
                                  children: [
                                    const SizedBox(width: 20),
                                    Icon(YoinSymbols.add, size: 24, color: scheme.onSurfaceVariant),
                                    const SizedBox(width: 12),
                                    Expanded(
                                      child: TextField(
                                        controller: _text,
                                        focusNode: _focus,
                                        enabled: widget.enabled,
                                        style: style?.copyWith(color: scheme.onSurface),
                                        cursorColor: scheme.primary,
                                        textInputAction: TextInputAction.done,
                                        decoration: InputDecoration(
                                          border: none,
                                          enabledBorder: none,
                                          focusedBorder: none,
                                          disabledBorder: none,
                                          filled: false,
                                          isCollapsed: true,
                                          hintText: words.playlistNew,
                                          hintStyle: style?.copyWith(color: scheme.onSurfaceVariant),
                                          hintMaxLines: 1,
                                        ),
                                        onSubmitted: (_) => _submit(),
                                      ),
                                    ),
                                    SizedBox.square(
                                      dimension: 48,
                                      child: ImageTap(
                                        label: words.playlistCreate,
                                        onTap: widget.enabled ? _submit : null,
                                        builder: (context, press) => Transform.scale(
                                          scale: 1 - .06 * press,
                                          child: Icon(YoinSymbols.check, size: 24, color: scheme.onSurfaceVariant),
                                        ),
                                      ),
                                    ),
                                    const SizedBox(width: 8),
                                  ],
                                ),
                              ),
                            ),
                          ),
                        ),
                      ),
                    ),
            ),
            const SizedBox(width: 8),
            SizedBox.square(
              dimension: imageBarHeight,
              child: Opacity(
                opacity: step(.1, .7, open),
                child: ImageTap(
                  label: words.playlistCancel,
                  onTap: widget.enabled ? widget.model.showSongs : null,
                  builder: (context, press) => Transform.scale(
                    scale: mix(.4, 1, math.max(0, open)) * (1 - .06 * press),
                    child: DecoratedBox(
                      decoration: BoxDecoration(color: imageQuiet(scheme), shape: BoxShape.circle),
                      child: Icon(YoinSymbols.close, size: 28, color: scheme.onSurface),
                    ),
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
