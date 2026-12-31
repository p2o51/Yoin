/// What came back to an opened Inbox picture from another app and is no song
/// (YOI-226; Android InboxImageCopied.kt), between the keys and the songs, all
/// in one shape: a text opens to be split another way, an album, an artist or a playlist opens where it is.
library;

import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../platform/openin/open_in_host.dart' show InboxPaste;
import '../../theme/tokens.dart';
import '../../ui/component/media_artwork.dart';
import 'inbox_image_live.dart';
import 'inbox_image_parts.dart';
import 'inbox_image_state.dart';
import 'inbox_image_strings.dart';
import 'inbox_paste_slot.dart';

/// How high the texts and links over the songs are: a cover, or two lines where the type is larger.
double imageCopiedHeight(BuildContext context) {
  final type = Theme.of(context).textTheme;
  return math.max(56, lineOf(context, type.titleSmall) + lineOf(context, type.bodySmall) + 16);
}

/// [paste] stands before them while something was copied outside since the page was left.
class ImageCopiedRow extends StatefulWidget {
  const ImageCopiedRow({
    super.key,
    required this.things,
    required this.live,
    required this.nudged,
    required this.paste,
    required this.onPasted,
    required this.onOpen,
    required this.onMenu,
  });

  final List<ImageCopiedUi> things;
  final LivePlan live;
  final ImageBeat? nudged;
  final bool paste;
  final ValueChanged<InboxPaste> onPasted;
  final ValueChanged<ImageCopiedUi> onOpen;
  final ValueChanged<ImageCopiedUi> onMenu;

  @override
  State<ImageCopiedRow> createState() => _ImageCopiedRowState();
}

class _ImageCopiedRowState extends State<ImageCopiedRow> {
  bool get _any => widget.things.isNotEmpty || widget.paste;

  /// On their way out they are still what they were.
  late List<ImageCopiedUi> _held = widget.things;
  late bool _pasted = widget.paste;

  @override
  void didUpdateWidget(ImageCopiedRow old) {
    super.didUpdateWidget(old);
    if (!_any) return;
    _held = widget.things;
    _pasted = widget.paste;
  }

  @override
  Widget build(BuildContext context) {
    final live = widget.live;
    final nudged = widget.nudged;
    return LiveAt(
      live: live,
      rect: () => Rect.fromLTWH(live.columnLeft, live.copiedTop, live.columnWidth, live.copiedHeight),
      child: Sprung.arrival(
        shown: _any,
        from: 0,
        child: ComingRow(
          beat: nudged == null ? null : (key: nudged.key, n: nudged.n),
          pieces: [
            if (_pasted) ('paste', _PasteKey(onPasted: widget.onPasted)),
            for (final thing in _held)
              (
                thing.id,
                Stirring(
                  beat: nudged != null && nudged.key == thing.id ? nudged.n : null,
                  by: .06,
                  child: _Thing(thing, onOpen: () => widget.onOpen(thing), onMenu: () => widget.onMenu(thing)),
                ),
              ),
          ],
        ),
        builder: (context, there, child) => !_any && there < .01
            ? const SizedBox.shrink()
            : IgnorePointer(
                ignoring: !_any,
                child: ExcludeSemantics(
                  excluding: !_any,
                  child: Opacity(opacity: there.clamp(0.0, 1.0), child: child),
                ),
              ),
      ),
    );
  }
}

/// 粘贴: the system's own button stands on it, so one tap reads the clipboard without asking for more.
class _PasteKey extends StatelessWidget {
  const _PasteKey({required this.onPasted});

  final ValueChanged<InboxPaste> onPasted;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Center(
      child: InboxPasteSlot(
        onPasted: onPasted,
        child: Container(
          height: InboxDropTokens.pillHeight,
          padding: const EdgeInsets.symmetric(horizontal: InboxDropTokens.pillPadding),
          decoration: ShapeDecoration(color: scheme.primary, shape: const StadiumBorder()),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(YoinSymbols.copy, size: InboxDropTokens.pillIcon, color: scheme.onPrimary),
              const SizedBox(width: InboxDropTokens.pillGap),
              Text(
                InboxImageStrings.of(context).dropPaste,
                style: Theme.of(context).textTheme.labelLarge?.copyWith(color: scheme.onPrimary),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _Thing extends StatelessWidget {
  const _Thing(this.thing, {required this.onOpen, required this.onMenu});

  final ImageCopiedUi thing;
  final VoidCallback onOpen;
  final VoidCallback onMenu;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final type = Theme.of(context).textTheme;
    final s = InboxImageStrings.of(context);
    final text = thing.kind == ImageCopiedKind.text;
    final title = text ? s.copiedText : thing.name;
    final line = text ? s.songs(thing.songs) : s.copiedKind(thing.kind);
    return ImageTap(
      label: '$title, $line',
      onTap: onOpen,
      onLongPress: onMenu,
      longPressHint: s.linkMenu,
      focusRadius: 20,
      builder: (context, press) => Transform.scale(
        scale: 1 - .04 * press,
        child: Container(
          decoration: BoxDecoration(
            color: Color.lerp(imageQuiet(scheme), scheme.onSurface, .06 * press),
            borderRadius: BorderRadius.circular(20),
          ),
          padding: const EdgeInsetsDirectional.only(start: 8, end: 20),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              SizedBox.square(dimension: 40, child: CopiedCover(thing)),
              const SizedBox(width: 12),
              ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 200),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      title,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: type.titleSmall?.copyWith(color: scheme.onSurface),
                    ),
                    Text(
                      line,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: type.bodySmall?.copyWith(color: scheme.onSurfaceVariant),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// An artist's is round, as everywhere; a text and a page Yoin doesn't know have a mark of their own.
class CopiedCover extends StatelessWidget {
  const CopiedCover(this.thing, {super.key});

  final ImageCopiedUi thing;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final mark = switch (thing.kind) {
      ImageCopiedKind.text => YoinSymbols.article,
      ImageCopiedKind.other => YoinSymbols.link,
      _ => null,
    };
    if (mark != null) {
      return DecoratedBox(
        decoration: BoxDecoration(color: scheme.surfaceContainerLow, shape: BoxShape.circle),
        child: Center(child: Icon(mark, size: 24, color: scheme.onSurface)),
      );
    }
    return MediaArtwork(
      url: thing.coverUrl,
      fallbackIcon: switch (thing.kind) {
        ImageCopiedKind.artist => YoinSymbols.artist,
        ImageCopiedKind.playlist => YoinSymbols.playlist,
        _ => YoinSymbols.album,
      },
      letterName: thing.kind == ImageCopiedKind.playlist ? thing.name : null,
      circle: thing.kind == ImageCopiedKind.artist,
      radius: 8,
      decodeWidth: 160,
    );
  }
}
