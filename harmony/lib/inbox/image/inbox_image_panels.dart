/// What opens over an opened Inbox picture's page (YOI-226; Android
/// InboxImagePanels.kt): ⋯, and the accounts. Each grows out of its key.
library;

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../nowplaying/haptics.dart';
import 'inbox_image_bar.dart';
import 'inbox_image_model.dart';
import 'inbox_image_parts.dart';
import 'inbox_image_plan.dart';
import 'inbox_image_state.dart';

enum ImagePanel { more, sources }

const double _air = 8;
const double _lift = 6;
const double _corner = 28;
const double _menuWidth = 232;
const double _sourcesWidth = 304;
const Duration _copiedFor = Duration(milliseconds: 700);

/// A panel grown out of its key ([from]) and back into it: down where there is room for it, else up. A tap beside it
/// closes it. [builder] is given how far it is out.
class _GrownPanel extends StatefulWidget {
  const _GrownPanel({
    required this.open,
    required this.from,
    required this.space,
    required this.width,
    required this.title,
    required this.onClose,
    required this.builder,
  });

  final bool open;
  final Rect Function() from;
  final ImageSpace space;
  final double width;
  final String title;
  final VoidCallback onClose;
  final Widget Function(BuildContext context, double out) builder;

  @override
  State<_GrownPanel> createState() => _GrownPanelState();
}

class _GrownPanelState extends State<_GrownPanel> with SingleTickerProviderStateMixin {
  late final Moving _out = Moving(this, 0);

  @override
  void didUpdateWidget(_GrownPanel old) {
    super.didUpdateWidget(old);
    if (old.open == widget.open) return;
    _out.to(
      widget.open ? 1 : 0,
      widget.open ? ImageSprings.place : ImageSprings.close,
      reduced: ImageSprings.reducedIn(context),
    );
  }

  @override
  void dispose() {
    _out.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final scale = (MediaQuery.textScalerOf(context).scale(10) / 10).clamp(1.0, 1.6);
    final space = widget.space;
    final width = math.min(widget.width * scale, space.width - space.left - space.right - 2 * _air);
    return AnimatedBuilder(
      animation: _out.animation,
      builder: (context, _) {
        final out = _out.value;
        if (!widget.open && out < .01) return const SizedBox.shrink();
        return Stack(
          children: [
            if (widget.open) ModalBarrier(onDismiss: widget.onClose, semanticsLabel: widget.title),
            Positioned.fill(
              child: CustomSingleChildLayout(
                delegate: _PanelLayout(widget.from(), space, width, out),
                child: IgnorePointer(
                  ignoring: !widget.open,
                  child: ExcludeSemantics(
                    excluding: !widget.open,
                    child: Opacity(
                      opacity: step(0, .15, out),
                      child: PhysicalShape(
                        clipper: _PanelClip(widget.from(), space, width, out),
                        clipBehavior: Clip.antiAlias,
                        color: scheme.surfaceContainerHighest,
                        elevation: _lift * out.clamp(0.0, 1.0),
                        child: Semantics(
                          container: true,
                          explicitChildNodes: true,
                          scopesRoute: true,
                          namesRoute: true,
                          label: widget.title,
                          child: widget.builder(context, out),
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ],
        );
      },
    );
  }
}

/// Where the panel is out of [key], as large as [high] at last: whether it goes down, and what of it is there.
({bool down, double w, double h}) _grownOf(Rect key, ImageSpace space, double wide, double high, double out) {
  final top = space.top + _air;
  final foot = space.height - space.bottom - _air;
  return (
    down: key.top + high <= foot || foot - key.top >= key.bottom - top,
    w: math.max(0, mix(key.width, wide, out)),
    h: math.max(0, mix(key.height, high, out)),
  );
}

class _PanelLayout extends SingleChildLayoutDelegate {
  _PanelLayout(this.key, this.space, this.wide, this.out);

  final Rect key;
  final ImageSpace space;
  final double wide;
  final double out;

  @override
  BoxConstraints getConstraintsForChild(BoxConstraints constraints) {
    final top = space.top + _air;
    final foot = space.height - space.bottom - _air;
    return BoxConstraints(
      minWidth: wide,
      maxWidth: wide,
      maxHeight: math.max(0, math.max(foot - key.top, key.bottom - top)),
    );
  }

  @override
  Offset getPositionForChild(Size size, Size child) {
    final g = _grownOf(key, space, wide, child.height, out);
    // Towards the side there is more page on.
    final left = _fromRight(key, space, wide)
        ? key.right - g.w
        : math.max(space.left + _air, math.min(key.left, space.width - space.right - _air - wide));
    return Offset(left, g.down ? key.top : key.bottom - g.h);
  }

  @override
  bool shouldRelayout(_PanelLayout old) =>
      old.key != key || old.out != out || old.wide != wide || !identical(old.space, space);
}

bool _fromRight(Rect key, ImageSpace space, double wide) => key.right - wide >= space.left + _air;

/// The part of the panel that is out, from its first corner.
class _PanelClip extends CustomClipper<Path> {
  _PanelClip(this.key, this.space, this.wide, this.out);

  final Rect key;
  final ImageSpace space;
  final double wide;
  final double out;

  @override
  Path getClip(Size size) {
    final g = _grownOf(key, space, wide, size.height, out);
    final corner = mix(math.min(key.height, key.width) / 2, _corner, out.clamp(0.0, 1.0));
    return Path()..addRRect(RRect.fromRectAndRadius(Rect.fromLTWH(0, 0, g.w, g.h), Radius.circular(corner)));
  }

  @override
  bool shouldReclip(_PanelClip old) => old.out != out || old.key != key || old.wide != wide;
}

/// What the menu asks of the phone.
@immutable
final class ImageMenuDoes {
  const ImageMenuDoes({
    required this.copy,
    required this.google,
    required this.sharePicture,
    required this.addPictures,
  });

  final ValueChanged<String> copy;
  final ValueChanged<String> google;
  final VoidCallback sharePicture;
  final VoidCallback addPictures;
}

typedef _Item = ({ImageMark mark, String label, bool stays, bool? on, VoidCallback onTap});

_Item _item(ImageMark mark, String label, VoidCallback onTap, {bool stays = false, bool? on}) =>
    (mark: mark, label: label, stays: stays, on: on, onTap: onTap);

/// ⋯, the page's only menu. The picture in view: shared, taken out, and more put beside it; its words: copied, read again,
/// cleared. While words are chosen: what else can be done with those. Under it, where the text went when it went anywhere.
class ImageMenu extends StatefulWidget {
  const ImageMenu({
    super.key,
    required this.open,
    required this.from,
    required this.space,
    required this.state,
    required this.model,
    required this.does,
    required this.onClose,
  });

  final bool open;
  final Rect Function() from;
  final ImageSpace space;
  final InboxImageScreenState state;
  final InboxImageModel model;
  final ImageMenuDoes does;
  final VoidCallback onClose;

  @override
  State<ImageMenu> createState() => _ImageMenuState();
}

class _ImageMenuState extends State<ImageMenu> {
  bool _copied = false;
  Timer? _timer;

  /// What it showed when it was open: 清除 and 重新识别 change the picture at once, and its rows would go while it is
  /// still fading.
  late InboxImageScreenState _said = widget.state;

  @override
  void didUpdateWidget(ImageMenu old) {
    super.didUpdateWidget(old);
    if (widget.open) _said = widget.state;
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  void _copy(String text) {
    widget.does.copy(text);
    setState(() => _copied = true);
    _timer?.cancel();
    _timer = Timer(_copiedFor, () {
      widget.onClose();
      _timer = Timer(_copiedFor, () => setState(() => _copied = false));
    });
  }

  List<_Item> _items() {
    final s = widget.model.wording.image;
    final model = widget.model;
    final copy = ImageMark(_copied ? YoinSymbols.check : YoinSymbols.copy);
    // The system's sheet, which saves it to the photos too.
    final share = _item(const ImageMark(YoinSymbols.share), s.sharePicture, widget.does.sharePicture);
    if (_said.words case final words?) {
      final query = words.query.trim();
      return [
        if (words.tiles.isNotEmpty)
          _item(ImageMark.words, s.byLetter, () => model.byLetter(!words.letters), on: words.letters),
        if (query.isNotEmpty) ...[
          _item(copy, s.copy, () => _copy(query), stays: true),
          _item(const ImageMark(YoinSymbols.search), s.googleSearch, () => widget.does.google(query)),
        ],
        share,
      ];
    }
    final text = _said.picture?.text ?? '';
    final any = text.trim().isNotEmpty;
    return [
      share,
      _item(const ImageMark(YoinSymbols.add), s.addPictures, widget.does.addPictures),
      _item(const ImageMark(YoinSymbols.close), s.takeOut, () => unawaited(model.takeOut())),
      if (any) _item(copy, s.copyText, () => _copy(text), stays: true),
      _item(const ImageMark(YoinSymbols.refresh), s.reread, model.reread),
      if (any || _said.songs.isNotEmpty)
        _item(const ImageMark(YoinSymbols.delete), s.clear, () => unawaited(model.clearReading())),
    ];
  }

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final type = Theme.of(context).textTheme;
    final s = widget.model.wording.image;
    return _GrownPanel(
      open: widget.open,
      from: widget.from,
      space: widget.space,
      width: _menuWidth,
      title: s.more,
      onClose: widget.onClose,
      builder: (context, out) => SingleChildScrollView(
        padding: const EdgeInsets.symmetric(vertical: 8),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            for (final (i, item) in _items().indexed)
              _Arrives(
                index: i,
                out: out,
                child: ImageTap(
                  label: item.label,
                  toggled: item.on,
                  focusRadius: 16,
                  onTap: () {
                    if (!item.stays) widget.onClose();
                    item.onTap();
                  },
                  builder: (context, press) => ColoredBox(
                    color: scheme.onSurface.withValues(alpha: .06 * press),
                    child: ConstrainedBox(
                      constraints: const BoxConstraints(minHeight: 48),
                      child: Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
                        child: Row(
                          children: [
                            ImageMarkView(item.mark, color: scheme.onSurface),
                            const SizedBox(width: 12),
                            Expanded(
                              child: Text(item.label, style: type.bodyLarge?.copyWith(color: scheme.onSurface)),
                            ),
                            if (item.on ?? false) Icon(YoinSymbols.check, size: 24, color: scheme.primary),
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            if (_said.textSent && _said.words == null)
              Opacity(
                opacity: step(.6, 1, out),
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(16, 4, 16, 8),
                  child: Text(s.privacyCloud, style: type.bodySmall?.copyWith(color: scheme.onSurfaceVariant)),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

/// The accounts, each with how many of the songs it has: the one chosen is what the list shows, and what plays.
class ImageSources extends StatelessWidget {
  const ImageSources({
    super.key,
    required this.open,
    required this.from,
    required this.space,
    required this.state,
    required this.model,
    required this.onClose,
  });

  final bool open;
  final Rect Function() from;
  final ImageSpace space;
  final InboxImageScreenState state;
  final InboxImageModel model;
  final VoidCallback onClose;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final type = Theme.of(context).textTheme;
    final s = model.wording.image;
    final all = [for (final a in state.sources) a.profile];
    return _GrownPanel(
      open: open,
      from: from,
      space: space,
      width: _sourcesWidth,
      title: s.source,
      onClose: onClose,
      builder: (context, out) => SingleChildScrollView(
        padding: const EdgeInsets.all(8),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            for (final (i, source) in state.sources.indexed)
              _Arrives(
                index: i,
                out: out,
                child: Builder(
                  builder: (context) {
                    final on = source.profile.id == state.source;
                    final ground = on ? scheme.primaryContainer : scheme.surfaceContainerHighest;
                    final ink = on ? scheme.onPrimaryContainer : scheme.onSurface;
                    return ImageTap(
                      label: source.profile.displayName,
                      value: source.asking ? s.lookingOne : s.songs(source.songs),
                      selected: on,
                      haptic: on ? YoinHaptics.click : YoinHaptics.confirm,
                      onTap: () {
                        model.chooseSource(source.profile.id);
                        onClose();
                      },
                      builder: (context, press) => Container(
                        constraints: const BoxConstraints(minHeight: 64),
                        padding: const EdgeInsetsDirectional.only(start: 12, end: 20),
                        decoration: ShapeDecoration(
                          color: Color.lerp(ground, scheme.onSurface, .06 * press),
                          shape: const StadiumBorder(),
                        ),
                        child: Row(
                          children: [
                            ImageAccountEmblem(source.profile, all: all, ring: ground, size: 40),
                            const SizedBox(width: 16),
                            Expanded(
                              child: Text(
                                source.profile.displayName,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: type.titleMedium?.copyWith(color: ink),
                              ),
                            ),
                            const SizedBox(width: 16),
                            if (source.asking)
                              const ImageLoader(size: 24)
                            else
                              Text(
                                s.songs(source.songs),
                                style: type.bodyMedium?.copyWith(color: on ? ink : scheme.onSurfaceVariant),
                              ),
                          ],
                        ),
                      ),
                    );
                  },
                ),
              ),
          ],
        ),
      ),
    );
  }
}

/// One after the other, as the panel opens.
class _Arrives extends StatelessWidget {
  const _Arrives({required this.index, required this.out, required this.child});

  final int index;
  final double out;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final i = math.min(index, 5);
    return Opacity(
      opacity: step(.35 + i * .07, .8 + i * .04, out),
      child: Transform.translate(offset: Offset(0, (1 - out) * -10 * i), child: child),
    );
  }
}
