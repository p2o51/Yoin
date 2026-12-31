/// The songs of an opened Inbox picture that aren't sure or not there (YOI-226;
/// Android InboxImagePrints.kt, MatchPrint): prints pinned up under the list,
/// the words as the picture has them, and what they may be.
library;

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../nowplaying/haptics.dart';
import '../../ui/component/media_artwork.dart';
import 'inbox_image_model.dart';
import 'inbox_image_parts.dart';
import 'inbox_image_state.dart';

const double imagePrintWidth = 156;
const double _air = 12;
const Color _paper = Color(0xFFFFFFFF);
const Color _ink = Color(0xFF363545);

double imagePrintsHeight(BuildContext context) {
  final type = Theme.of(context).textTheme;
  return imagePrintWidth + 14 + lineOf(context, type.titleSmall) * 2 + lineOf(context, type.bodySmall) + 2 * _air;
}

/// The newest stands first, where the falling song would have landed.
class ImagePrints extends StatefulWidget {
  const ImagePrints({super.key, required this.songs, required this.nudged, required this.model});

  final List<ImageSongUi> songs;
  final ImageBeat? nudged;
  final InboxImageModel model;

  @override
  State<ImagePrints> createState() => _ImagePrintsState();
}

class _ImagePrintsState extends State<ImagePrints> {
  /// On their way out they are still what they were.
  late List<ImageSongUi> _held = widget.songs;

  @override
  void didUpdateWidget(ImagePrints old) {
    super.didUpdateWidget(old);
    if (widget.songs.isNotEmpty) _held = widget.songs;
  }

  @override
  Widget build(BuildContext context) {
    final here = widget.songs.isNotEmpty;
    final nudged = widget.nudged;
    return Sprung.arrival(
      shown: here,
      from: 0,
      child: ComingRow(
        // The leaning corners reach past the row's own bounds.
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: _air),
        gap: 12,
        beat: nudged == null ? null : (key: nudged.key, n: nudged.n),
        pieces: [
          for (final song in _held)
            (
              song.key,
              Stirring(
                beat: nudged != null && nudged.key == song.key ? nudged.n : null,
                by: .05,
                child: _Print(song, model: widget.model),
              ),
            ),
        ],
      ),
      builder: (context, there, child) => !here && there < .01
          ? const SizedBox.shrink()
          : IgnorePointer(
              ignoring: !here,
              child: ExcludeSemantics(
                excluding: !here,
                child: Opacity(
                  opacity: there.clamp(0.0, 1.0),
                  child: Transform.translate(offset: Offset(0, (1 - there) * 20), child: child),
                ),
              ),
            ),
    );
  }
}

/// A tap looks for the song, ✕ takes it away, and the song it may be is taken by its name.
class _Print extends StatelessWidget {
  const _Print(this.song, {required this.model});

  final ImageSongUi song;
  final InboxImageModel model;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final type = Theme.of(context).textTheme;
    final s = model.wording.image;
    final unsure = song.state == ImageSongState.review;
    final line = unsure ? s.unsureState : s.notFound;
    final seed = song.key.codeUnits.fold<int>(0, (a, c) => (a * 31 + c) & 0xffff);
    final lean = (1.4 + (seed % 3) * .3) * (seed.isEven ? 1 : -1);
    void take() => unawaited(model.confirm(song.key));
    void remove() => unawaited(model.remove(song.key));
    return SizedBox(
      width: imagePrintWidth,
      child: Transform.rotate(
        angle: lean * math.pi / 180,
        child: Stack(
          fit: StackFit.expand,
          children: [
            ImageTap(
              label: '${song.words}, $line',
              hint: s.swap,
              haptic: YoinHaptics.tick,
              onTap: () => model.openWords(song.key),
              focusRadius: 6,
              actions: {
                if (unsure) CustomSemanticsAction(label: '${s.takeSong}, ${song.title}'): take,
                CustomSemanticsAction(label: s.remove): remove,
              },
              builder: (context, press) => Transform.scale(
                scale: 1 - .03 * press,
                child: Container(
                  decoration: BoxDecoration(color: _paper, borderRadius: BorderRadius.circular(4)),
                  padding: const EdgeInsets.all(6),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      AspectRatio(
                        aspectRatio: 1,
                        child: unsure
                            ? MediaArtwork(
                                url: song.coverUrl,
                                fallbackIcon: YoinSymbols.musicNote,
                                radius: 0,
                                decodeWidth: 480,
                              )
                            : ColoredBox(
                                color: scheme.secondaryContainer,
                                child: Icon(YoinSymbols.search, size: 40, color: scheme.onSecondaryContainer),
                              ),
                      ),
                      Expanded(
                        child: Padding(
                          padding: const EdgeInsets.fromLTRB(4, 8, 4, 0),
                          child: Text(
                            song.words,
                            maxLines: 2,
                            overflow: TextOverflow.ellipsis,
                            style: type.titleSmall?.copyWith(color: _ink),
                          ),
                        ),
                      ),
                      Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 4),
                        child: Text(
                          line,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: type.bodySmall?.copyWith(color: Color.lerp(_ink, _paper, .3)),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ),
            if (unsure)
              Positioned(
                left: 6,
                right: 6,
                top: imagePrintWidth - 6 - 48,
                height: 48,
                child: ImageTap(
                  label: [s.takeSong, song.title, ?song.artist].join(', '),
                  haptic: YoinHaptics.confirm,
                  onTap: take,
                  builder: (context, press) => Transform.scale(
                    scale: 1 - .04 * press,
                    child: Container(
                      margin: const EdgeInsets.all(6),
                      padding: const EdgeInsetsDirectional.only(start: 8, end: 12),
                      decoration: ShapeDecoration(color: scheme.primary, shape: const StadiumBorder()),
                      child: Row(
                        children: [
                          Icon(YoinSymbols.check, size: 20, color: scheme.onPrimary),
                          const SizedBox(width: 4),
                          Expanded(
                            child: Text(
                              song.title,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: type.labelLarge?.copyWith(color: scheme.onPrimary),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
            PositionedDirectional(
              top: 6,
              end: 6,
              width: 48,
              height: 48,
              child: ImageTap(
                label: '${model.wording.inbox.playlistRemove} ${song.words}',
                haptic: YoinHaptics.tick,
                onTap: remove,
                builder: (context, press) => Align(
                  alignment: AlignmentDirectional.topEnd,
                  child: Transform.scale(
                    scale: 1 - .08 * press,
                    child: Container(
                      width: 28,
                      height: 28,
                      margin: const EdgeInsets.all(6),
                      decoration: const BoxDecoration(color: _paper, shape: BoxShape.circle),
                      child: const Icon(YoinSymbols.close, size: 16, color: _ink),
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
