import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../app/providers.dart';
import '../data/model/model.dart';
import '../data/source/music_source.dart';
import '../library/album_library.dart';
import '../library/playlist_writes.dart';
import '../nowplaying/haptics.dart';
import '../shell/app_messages.dart';
import '../theme/motion.dart';

import '../theme/tokens.dart';
import '../ui/component/error_strings.dart';
import '../ui/component/expressive/expressive_shapes.dart';
import '../ui/component/expressive/expressive_surface_button.dart';
import '../ui/component/spring_cross_fade.dart';
import '../ui/component/user_message.dart';
import '../ui/component/yoin_loading_indicator.dart';
import 'detail_cache.dart';
import 'detail_strings.dart';

/// What the key beside the album's score keeps (YOI-253: it took the pen's place, since the score opens the comment
/// too). Where the service saves albums it is the ▾ menu's library row; where every album is in the library already
/// and albums can be favorites (a Subsonic server), the album's heart.
enum AlbumKeep {
  save(kept: false, acts: true),
  saving(kept: false, acts: false),
  inLibrary(kept: true, acts: false),
  favorite(kept: false, acts: true),
  unfavorite(kept: true, acts: true);

  const AlbumKeep({required this.kept, required this.acts});

  final bool kept;
  final bool acts;

  String label(DetailStrings strings) => switch (this) {
    save => strings.menuSaveToLibrary,
    saving => strings.menuSavingToLibrary,
    inLibrary => strings.menuInLibrary,
    favorite => strings.cdAddFavorite,
    unfavorite => strings.cdRemoveFavorite,
  };
}

/// Null — no key — on a service with neither, and until it is known which state the album is in.
final albumKeepProvider = Provider.autoDispose.family<AlbumKeep?, ({MediaId album, bool starred})>((ref, of) {
  final row = ref.watch(albumLibraryRowProvider(of.album));
  if (row != null) {
    return switch (row) {
      AlbumLibraryRow.save => AlbumKeep.save,
      AlbumLibraryRow.saving => AlbumKeep.saving,
      AlbumLibraryRow.inLibrary => AlbumKeep.inLibrary,
    };
  }
  final source = ref.watch(activeSourceProvider).value;
  if (source?.albumFavorites == null || of.album.provider != source!.provider) return null;
  final on = ref.watch(favoriteOverridesProvider.select((m) => m[of.album] ?? of.starred));
  return on ? AlbumKeep.unfavorite : AlbumKeep.favorite;
});

/// Whether the page can get a key at all, known before the album's state is.
final albumCanKeepProvider = Provider.autoDispose.family<bool, MediaId>((ref, album) {
  final source = ref.watch(activeSourceProvider).value;
  if (source == null || album.provider != source.provider) return false;
  return source.albumSaves != null || source.albumFavorites != null;
});

/// Puts [album] in the library and says when that failed: the ▾ menu's row and the key beside the score.
void saveAlbumToLibrary(BuildContext context, ProviderContainer container, MediaId album) {
  final account = container.read(playlistAccountProvider).value;
  final strings = DetailStrings.of(context);
  final errors = ErrorStrings.of(context);
  final say = container.read(appMessageSinkProvider);
  unawaited(() async {
    try {
      await container.read(albumLibraryProvider.notifier).save(album);
    } catch (error) {
      // Apple Music takes seconds, and the page may be closed by then; another account isn't told.
      if (container.read(playlistAccountProvider).value != account) return;
      say(userMessageOf(error)?.text(errors) ?? strings.albumSaveFailed);
    }
  }());
}

void _favoriteAlbum(BuildContext context, ProviderContainer container, MediaId album, {required bool on}) {
  final account = container.read(playlistAccountProvider).value;
  final overrides = container.read(favoriteOverridesProvider.notifier);
  final failed = DetailStrings.of(context).albumFavoriteFailed;
  final say = container.read(appMessageSinkProvider);
  unawaited(() async {
    if (await overrides.setAlbumFavorite(album, target: on, previous: !on)) {
      // The copy kept of the page has the heart as it was.
      container.read(detailCacheProvider).evict('album', album);
    } else if (container.read(playlistAccountProvider).value == account) {
      say(failed);
    }
  }());
}

abstract final class AlbumKeepTokens {
  static const double key = 40;
  static const double glyph = 20;

  /// The key grows in from this, its signs from [signFrom].
  static const double keyFrom = 0.7;
  static const double signFrom = 0.6;
}

/// The key, in a place of [AlbumKeepTokens.key] that stays when there is none: put where an empty place reads as
/// plain space, a state that comes late grows the key in and moves nothing around it.
class AlbumKeepKey extends ConsumerWidget {
  const AlbumKeepKey({super.key, required this.albumId, required this.starred});

  final MediaId albumId;

  /// The album's heart as the server had it.
  final bool starred;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final keep = ref.watch(albumKeepProvider((album: albumId, starred: starred)));
    final container = ProviderScope.containerOf(context, listen: false);
    return SizedBox.square(
      dimension: AlbumKeepTokens.key,
      child: SpringCrossFade(
        childKey: keep != null,
        scaleFrom: AlbumKeepTokens.keyFrom,
        child: keep == null
            ? const SizedBox.shrink()
            : AlbumKeepButton(
                keep: keep,
                onTap: () => switch (keep) {
                  AlbumKeep.save => saveAlbumToLibrary(context, container, albumId),
                  AlbumKeep.favorite => _favoriteAlbum(context, container, albumId, on: true),
                  AlbumKeep.unfavorite => _favoriteAlbum(context, container, albumId, on: false),
                  AlbumKeep.saving || AlbumKeep.inLibrary => null,
                },
              ),
      ),
    );
  }
}

/// The key's face: tonal, filled once the album is kept. One that only says so (in the library, on its way there)
/// isn't greyed out.
class AlbumKeepButton extends StatefulWidget {
  const AlbumKeepButton({super.key, required this.keep, required this.onTap});

  final AlbumKeep keep;
  final VoidCallback onTap;

  @override
  State<AlbumKeepButton> createState() => _AlbumKeepButtonState();
}

class _AlbumKeepButtonState extends State<AlbumKeepButton> with TickerProviderStateMixin {
  late final SpringValue _kept = SpringValue(
    vsync: this,
    initial: widget.keep.kept ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );
  late final AnimationController _scale = AnimationController.unbounded(vsync: this, value: 1);

  @override
  void didUpdateWidget(AlbumKeepButton old) {
    super.didUpdateWidget(old);
    final target = widget.keep.kept ? 1.0 : 0.0;
    MediaQuery.disableAnimationsOf(context) ? _kept.snapTo(target) : _kept.animateTo(target);
  }

  @override
  void dispose() {
    _kept.dispose();
    _scale.dispose();
    super.dispose();
  }

  Future<void> _tap() async {
    final keeping = !widget.keep.kept;
    keeping ? YoinHaptics.confirm() : YoinHaptics.tick();
    widget.onTap();
    if (MediaQuery.disableAnimationsOf(context)) return;
    // The heart's pop (FavoriteHeart), the one short tween.
    await _scale.animateTo(keeping ? 1.25 : 1.15, duration: const Duration(milliseconds: 90));
    if (!mounted) return;
    _scale.animateWith(SpringSimulation(YoinSprings.standardDefaultSpatial, _scale.value, 1, _scale.velocity));
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final keep = widget.keep;
    final label = keep.label(DetailStrings.of(context));
    return Tooltip(
      message: label,
      excludeFromSemantics: true,
      child: AnimatedBuilder(
        animation: Listenable.merge([_kept.animation, _scale]),
        builder: (context, _) {
          final kept = _kept.value.clamp(0.0, 1.0);
          final ink = Color.lerp(colors.onSecondaryContainer, colors.onSecondary, kept)!;
          return Transform.scale(
            scale: _scale.value,
            child: ExpressiveSurfaceButton(
              shapes: const InteractionShapes.fixed(CornerRadii.full),
              height: AlbumKeepTokens.key,
              color: Color.lerp(colors.secondaryContainer, colors.secondary, kept)!,
              contentColor: ink,
              semanticLabel: label,
              onTap: keep.acts ? _tap : null,
              child: SizedBox.square(
                dimension: AlbumKeepTokens.glyph,
                child: SpringCrossFade(
                  childKey: switch (keep) {
                    AlbumKeep.favorite || AlbumKeep.unfavorite => 'heart',
                    _ => keep,
                  },
                  scaleFrom: AlbumKeepTokens.signFrom,
                  child: switch (keep) {
                    AlbumKeep.saving => YoinLoadingIndicator(size: AlbumKeepTokens.glyph, contained: false, color: ink),
                    _ => Icon(
                      switch (keep) {
                        AlbumKeep.inLibrary => YoinSymbols.libraryAdded,
                        AlbumKeep.favorite => YoinSymbols.favorite,
                        AlbumKeep.unfavorite => YoinSymbols.favoriteFilled,
                        _ => YoinSymbols.libraryAdd,
                      },
                      size: AlbumKeepTokens.glyph,
                      color: ink,
                    ),
                  },
                ),
              ),
            ),
          );
        },
      ),
    );
  }
}

/// The phone hero's one row, its items centred on one line: the [emblem], then the [keep] key right beside it, or the
/// [comment] with the key after it at the row's end. The comment's lines leave the key its room from the start
/// ([keyExpected]), so a key that comes late wraps nothing anew; on a service without one they take the whole row.
/// Once the page has settled, the first words written (or the last cleared) move the key on a spring.
class AlbumScoreRow extends StatefulWidget {
  const AlbumScoreRow({
    super.key,
    required this.emblem,
    required this.keep,
    required this.comment,
    required this.keyExpected,
  });

  static const double gap = 20;

  final Widget emblem;
  final Widget keep;
  final Widget? comment;
  final bool keyExpected;

  @override
  State<AlbumScoreRow> createState() => _AlbumScoreRowState();
}

class _AlbumScoreRowState extends State<AlbumScoreRow> with SingleTickerProviderStateMixin {
  late final SpringValue _slide = SpringValue(
    vsync: this,
    initial: widget.comment == null ? 0 : 1,
    spring: YoinSprings.defaultSpatial,
  );
  late Widget? _words = widget.comment;

  /// The saved comment is read just after the page: until then it lands without a move (as the score does).
  bool _settled = false;
  late final Timer _settle = Timer(RatingBloomTokens.settle, () => _settled = true);

  @override
  void initState() {
    super.initState();
    _settle;
  }

  @override
  void didUpdateWidget(AlbumScoreRow old) {
    super.didUpdateWidget(old);
    if (widget.comment != null) _words = widget.comment;
    final target = widget.comment == null ? 0.0 : 1.0;
    _settled && !MediaQuery.disableAnimationsOf(context) ? _slide.animateTo(target) : _slide.snapTo(target);
  }

  @override
  void dispose() {
    _settle.cancel();
    _slide.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => _ScoreRow(
    slide: _slide.animation,
    keyExpected: widget.keyExpected,
    textDirection: Directionality.of(context),
    children: [
      widget.emblem,
      widget.keep,
      AnimatedBuilder(
        animation: _slide.animation,
        child: _words,
        builder: (context, words) {
          final alpha = _slide.value.clamp(0.0, 1.0);
          if (words == null || (alpha <= 0.001 && widget.comment == null)) return const SizedBox.shrink();
          return IgnorePointer(
            ignoring: widget.comment == null,
            child: Opacity(opacity: alpha, child: words),
          );
        },
      ),
    ],
  );
}

/// Emblem, key, comment.
class _ScoreRow extends MultiChildRenderObjectWidget {
  const _ScoreRow({
    required this.slide,
    required this.keyExpected,
    required this.textDirection,
    required super.children,
  });

  final Animation<double> slide;
  final bool keyExpected;
  final TextDirection textDirection;

  @override
  RenderObject createRenderObject(BuildContext context) => _RenderScoreRow(slide, keyExpected, textDirection);

  @override
  void updateRenderObject(BuildContext context, _RenderScoreRow renderObject) => renderObject
    ..keyExpected = keyExpected
    ..textDirection = textDirection;
}

class _ScoreRowPiece extends ContainerBoxParentData<RenderBox> {}

class _RenderScoreRow extends RenderBox
    with
        ContainerRenderObjectMixin<RenderBox, _ScoreRowPiece>,
        RenderBoxContainerDefaultsMixin<RenderBox, _ScoreRowPiece> {
  _RenderScoreRow(this._slide, this._keyExpected, this._textDirection);

  final Animation<double> _slide;

  bool _keyExpected;
  set keyExpected(bool value) {
    if (value == _keyExpected) return;
    _keyExpected = value;
    markNeedsLayout();
  }

  TextDirection _textDirection;
  set textDirection(TextDirection value) {
    if (value == _textDirection) return;
    _textDirection = value;
    markNeedsLayout();
  }

  @override
  void attach(PipelineOwner owner) {
    super.attach(owner);
    _slide.addListener(markNeedsLayout);
  }

  @override
  void detach() {
    _slide.removeListener(markNeedsLayout);
    super.detach();
  }

  @override
  void setupParentData(RenderBox child) {
    if (child.parentData is! _ScoreRowPiece) child.parentData = _ScoreRowPiece();
  }

  @override
  void performLayout() {
    const gap = AlbumScoreRow.gap;
    final width = constraints.maxWidth;
    final [emblem, key, comment] = getChildrenAsList();
    final loose = BoxConstraints(maxWidth: width);
    emblem.layout(loose, parentUsesSize: true);
    key.layout(loose, parentUsesSize: true);
    final start = emblem.size.width + gap;
    final room = width - start - (_keyExpected ? key.size.width + gap : 0);
    comment.layout(BoxConstraints(maxWidth: math.max(0, room)), parentUsesSize: true);
    final height = math.max(emblem.size.height, math.max(key.size.height, comment.size.height));
    void place(RenderBox child, double x) {
      (child.parentData! as _ScoreRowPiece).offset = Offset(
        _textDirection == TextDirection.ltr ? x : width - x - child.size.width,
        (height - child.size.height) / 2,
      );
    }

    place(emblem, 0);
    place(comment, start);
    place(key, start + (width - key.size.width - start) * _slide.value);
    size = constraints.constrain(Size(width, height));
  }

  @override
  void paint(PaintingContext context, Offset offset) => defaultPaint(context, offset);

  @override
  bool hitTestChildren(BoxHitTestResult result, {required Offset position}) =>
      defaultHitTestChildren(result, position: position);
}
