import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../app/providers.dart';
import '../../data/model/model.dart';
import '../../detail/playback_projection.dart' show trackPlayStateProvider;
import '../../theme/motion.dart';
import '../../theme/tokens.dart';
import '../../ui/component/seam/seam_dissolve.dart' show SeamDissolve, SeamPrint;
import '../home_album_memory_mark.dart';
import '../home_metrics.dart';
import '../../ui/component/artwork_image.dart';
import '../../ui/component/artwork_swap.dart';
import '../../settings/account_identity.dart' show monogramOf;
import '../../ui/component/cover_band_badges.dart';
import '../../ui/component/letter_cover.dart';
import '../home_ui_state.dart';
import 'backdrop_shapes.dart';
import 'cover_palette.dart';
import 'elastic_press.dart';

/// Server request sizes (px): Jump Back In asks for 480, everything else 320.
abstract final class HomeCoverRequest {
  static const int jbi = 480;
  static const int standard = 320;
}

/// A cover's URL and the decoded image a card shows (shared with the palette).
@immutable
final class HomeCoverImage {
  const HomeCoverImage(this.url, this.image, {this.decodeWidth});
  final String url;
  final ImageProvider image;

  /// The px [image] is decoded at.
  final int? decodeWidth;
}

/// Resolves [cover] through the active source; decodes at [side] × dpr.
HomeCoverImage? resolveHomeCover(WidgetRef ref, BuildContext context, CoverRef? cover, {required int requestSize, required double side}) {
  if (cover == null) return null;
  // The tip pages' made-up covers need no source.
  final url = cover is CoverUrl && DemoArtwork.parse(cover.url) != null
      ? cover.url
      : ref.watch(activeSourceProvider).value?.resolveCoverUrl(cover, size: requestSize);
  if (url == null) return null;
  final px = (side * MediaQuery.devicePixelRatioOf(context)).round().clamp(1, requestSize);
  return HomeCoverImage(url, artworkImageProvider(url, cacheWidth: px), decodeWidth: px);
}

IconData homeFallbackIcon(HomeCardKind kind) => switch (kind) {
      HomeCardKind.album => YoinSymbols.album,
      HomeCardKind.song => YoinSymbols.musicNote,
      HomeCardKind.playlist => YoinSymbols.playlist,
      HomeCardKind.artist => YoinSymbols.artist,
    };

/// ExpressiveMediaArtwork: the type icon on surfaceContainerHighest (tonal
/// elevation 1), the image coming in over it on the effects spring. A failed
/// cover shows the icon while it retries ([ArtworkContent]). A playlist shows its
/// letter cover ([LetterCover] of [letterName]) in the icon's place. No border.
class HomeArtwork extends StatelessWidget {
  const HomeArtwork({super.key, required this.image, required this.kind, required this.size, this.radius = ShapeTokens.thumb, this.circle = false, this.letterName});

  final HomeCoverImage? image;
  final HomeCardKind kind;
  final double size;
  final double radius;
  final bool circle;

  /// The item's name, read for a playlist only (its letter cover).
  final String? letterName;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final surface = ElevationOverlay.applySurfaceTint(colors.surfaceContainerHighest, colors.surfaceTint, HomeBackdropMetrics.tonalElevation);
    final name = kind == HomeCardKind.playlist ? letterName : null;
    final content = ColoredBox(
      color: surface,
      child: ArtworkContent(
        url: image?.url,
        decodeWidth: image?.decodeWidth,
        fallback: name != null
            ? LetterCover(name, glyph: homeFallbackIcon(kind))
            : ArtworkFallbackIcon(homeFallbackIcon(kind), size: HomeBackdropMetrics.fallbackIcon),
      ),
    );
    return SizedBox.square(
      dimension: size,
      // Near the bar the cover breaks into the bottom field (seamDissolve).
      child: SeamDissolve(
        round: circle,
        child: circle
            ? ClipOval(child: content)
            : ClipRSuperellipse(borderRadius: BorderRadius.circular(radius), child: content),
      ),
    );
  }
}

/// WidgetBackdropArtwork: the entity shape filled with the cover's palette
/// base (fallback secondaryContainer), the cover at 72 % bottom-end on top.
/// Pressing (an enclosing [ElasticPress]) morphs the shape toward the rounded
/// Triangle on the Expressive fast spatial spring and presses the cover 0.97.
/// Artists draw a bare full-size circle cover. A playlist with no artwork wears
/// its letter cover, the shape behind it in that cover's backdrop colour.
///
/// An album's kind ([kindTag], "EP" / "Single"), its [version] and its Explicit "E" ([explicit]) sit on the
/// shape's band above the cover, never on the art ([CoverBandBadges], PR #343): the kind and the version as
/// plain words in a shade of the shape's colour ("EP · 全景声", owner 2026-11-29), the E the one solid block.
class BackdropCover extends ConsumerWidget {
  const BackdropCover({
    super.key,
    required this.cover,
    required this.kind,
    required this.size,
    this.requestSize = HomeCoverRequest.standard,
    this.markAlbum,
    this.mark,
    this.version,
    this.explicit = false,
    this.kindTag,
    this.pressMorph = true,
    this.bandOpacity,
    this.songId,
    this.letterName,
  }) : assert(kind != HomeCardKind.playlist || letterName != null, 'a playlist cover needs its name');

  /// The item's name. Required for a playlist, whose letter cover it makes ([LetterCover]); unread otherwise.
  final String? letterName;

  /// The song behind the cover: while it is the current one, the backdrop holds the rounded Triangle a press
  /// morphs to (YOI-72), so the playing cell stands out at a glance. Null: an album, a playlist, or a place
  /// that doesn't say what is playing.
  final MediaId? songId;

  /// The band's marks fade with this (Library's grid ↔ list switch: gone in a list row); null = shown.
  final Animation<double>? bandOpacity;

  /// The album's version, a word on the band; null = none.
  final String? version;

  /// The release (or song) is marked explicit: the "E" on the band.
  final bool explicit;

  /// The release's kind worth a label ("EP", "Single"; [coverKindTag]), first on the band.
  final String? kindTag;

  /// The shape morphs toward the Triangle while pressed. Off for Library's grid: a static shape per
  /// cover (Android pressMorph = false; only the playing song's moves), a grid holds dozens of them.
  final bool pressMorph;

  final CoverRef? cover;
  final HomeCardKind kind;
  final double size;
  final int requestSize;

  /// The album whose memory mark the cover wears (home_album_memory_mark.dart),
  /// on the cover's own footprint, pressed with it; null = a bare cover.
  final MediaId? markAlbum;

  /// A mark given outright instead of Home's ([markAlbum]): Library search's,
  /// read from the memory ledger. Null with [markAlbum] null = a bare cover.
  final HomeAlbumMemoryMark? mark;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    if (kind == HomeCardKind.artist) {
      final image = resolveHomeCover(ref, context, cover, requestSize: requestSize, side: size);
      return HomeArtwork(image: image, kind: kind, size: size, circle: true);
    }
    final song = songId;
    final playing = song != null && ref.watch(trackPlayStateProvider(song).select((s) => s.current));
    final artworkSide = size * HomeBackdropMetrics.artworkFraction;
    final image = resolveHomeCover(ref, context, cover, requestSize: requestSize, side: artworkSide);
    final scheme = Theme.of(context).colorScheme;
    // No artwork at all: the shape is the letter cover's own colour, not the palette's fallback.
    final fallback = kind == HomeCardKind.playlist && image == null
        ? LetterCoverColors.of(monogramOf(letterName ?? ''), scheme).backdrop
        : scheme.secondaryContainer;
    // The shape and its cover break up as one print (a card around it takes them into its own).
    return SeamPrint(
      child: SizedBox.square(
        dimension: size,
        child: Stack(
          children: [
            Positioned.fill(
              // One palette read for the shape and the band's labels, whose ink is read off the shape's colour.
              child: BackdropColorBuilder(
                cacheKey: image?.url,
                image: image?.image,
                fallback: fallback,
                builder: (context, base, _) => Stack(
                  fit: StackFit.expand,
                  children: [
                    SeamDissolve(
                      child: _BackdropShape(kind: kind, color: base, held: playing, pressMorph: pressMorph),
                    ),
                    if (version != null || explicit || kindTag != null)
                      _fadedBy(
                        bandOpacity,
                        CoverBandBadges(
                          coverFraction: HomeBackdropMetrics.artworkFraction,
                          bandColor: base,
                          kind: kindTag,
                          version: version,
                          explicit: explicit,
                          stickerRoom: markAlbum != null || mark != null,
                        ),
                      ),
                  ],
                ),
              ),
            ),
            Align(
              alignment: AlignmentDirectional.bottomEnd,
              child: _PressedArtwork(
                child: markAlbum == null && mark == null
                    ? HomeArtwork(image: image, kind: kind, size: artworkSide, letterName: letterName)
                    : Stack(
                        clipBehavior: Clip.none,
                        children: [
                          HomeArtwork(image: image, kind: kind, size: artworkSide),
                          // Its disc half over the cover's top edge at the end corner: inside the backdrop.
                          PositionedDirectional(
                            top: -HomeTokens.memoryMarkLift,
                            end: 0,
                            child: markAlbum == null
                                ? AlbumMemoryMarkSticker(mark: mark, coverUrl: image?.url, coverImage: image?.image)
                                : AlbumMemoryMarkSlot(
                                    album: markAlbum!,
                                    coverUrl: image?.url,
                                    coverImage: image?.image,
                                  ),
                          ),
                        ],
                      ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

Widget _fadedBy(Animation<double>? opacity, Widget child) =>
    opacity == null ? child : FadeTransition(opacity: opacity, child: child);

/// The backdrop's shape: [kind]'s own, or the rounded Triangle while [held] (the song playing now, YOI-72)
/// or pressed (with [pressMorph]), sprung there and back. A shape that is neither stays a plain static
/// outline with no spring behind it: Library's grid holds dozens of cells that never play.
class _BackdropShape extends StatefulWidget {
  const _BackdropShape({required this.kind, required this.color, required this.held, required this.pressMorph});
  final HomeCardKind kind;
  final Color color;
  final bool held;
  final bool pressMorph;

  @override
  State<_BackdropShape> createState() => _BackdropShapeState();
}

class _BackdropShapeState extends State<_BackdropShape> with SingleTickerProviderStateMixin {
  SpringValue? _morph;
  ValueListenable<bool>? _pressed;

  /// Built the first time the shape has somewhere to go; opens on the triangle when the song already plays.
  SpringValue _spring({double initial = 0}) =>
      _morph ??= SpringValue(vsync: this, initial: initial, spring: YoinSprings.fastSpatial);

  @override
  void initState() {
    super.initState();
    if (widget.held) _spring(initial: 1);
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _listen();
  }

  void _listen() {
    final pressed = widget.pressMorph ? PressedScope.maybeOf(context) : null;
    if (identical(pressed, _pressed)) return;
    _pressed?.removeListener(_onPressed);
    _pressed = pressed?..addListener(_onPressed);
  }

  double get _target => widget.held || (_pressed?.value ?? false) ? 1 : 0;

  void _onPressed() {
    if (MediaQuery.disableAnimationsOf(context)) return;
    if (_morph == null) {
      // The static outline gives way to one that follows the spring.
      setState(_spring);
    }
    _morph!.animateTo(_target);
  }

  @override
  void didUpdateWidget(_BackdropShape oldWidget) {
    super.didUpdateWidget(oldWidget);
    _listen();
    if (widget.held == oldWidget.held) return;
    if (MediaQuery.disableAnimationsOf(context)) {
      _spring().snapTo(widget.held ? 1 : 0);
    } else {
      _spring().animateTo(_target);
    }
  }

  @override
  void dispose() {
    _pressed?.removeListener(_onPressed);
    _morph?.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => CustomPaint(
    painter: BackdropShapePainter(widget.kind, widget.color, _morph?.animation ?? kAlwaysDismissedAnimation),
  );
}

/// Paints [kind]'s backdrop in [color], pressed [morph] of the way to the
/// Triangle (the outline is re-resolved per frame; nothing rebuilds).
class BackdropShapePainter extends CustomPainter {
  BackdropShapePainter(this.kind, this.color, this.morph) : super(repaint: morph);

  final HomeCardKind kind;
  final Color color;
  final Animation<double> morph;

  @override
  void paint(Canvas canvas, Size size) {
    final path = BackdropShapes.pressedPath(kind, morph.value, size);
    canvas.drawPath(path, Paint()..color = color..isAntiAlias = true);
  }

  @override
  bool shouldRepaint(BackdropShapePainter old) => old.kind != kind || old.color != color || old.morph != morph;
}

/// The inner cover's own press (0.97 inside the card's 0.97).
class _PressedArtwork extends StatefulWidget {
  const _PressedArtwork({required this.child});
  final Widget child;

  @override
  State<_PressedArtwork> createState() => _PressedArtworkState();
}

class _PressedArtworkState extends State<_PressedArtwork> with SingleTickerProviderStateMixin {
  late final SpringValue _scale = SpringValue(vsync: this, initial: 1, spring: YoinSprings.standardDefaultSpatial);

  @override
  void initState() {
    super.initState();
    // Create eagerly: a lazy field first read in dispose() would build a ticker on a dead element.
    _scale;
  }
  ValueListenable<bool>? _pressed;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final pressed = PressedScope.maybeOf(context);
    if (!identical(pressed, _pressed)) {
      _pressed?.removeListener(_onPressed);
      _pressed = pressed?..addListener(_onPressed);
    }
  }

  void _onPressed() {
    if (MediaQuery.disableAnimationsOf(context)) return;
    _scale.animateTo(_pressed!.value ? HomePressMetrics.pressedScale : 1);
  }

  @override
  void dispose() {
    _pressed?.removeListener(_onPressed);
    _scale.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) =>
      ScaleTransition(scale: _scale.animation, alignment: Alignment.bottomRight, child: widget.child);
}
