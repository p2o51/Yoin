import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../app/providers.dart';
import '../data/model/model.dart';
import '../data/release/release_marks.dart';
import '../data/source/music_source.dart';
import '../desktop/desktop_layout.dart';
import '../desktop/desktop_strings.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/cover_art.dart';
import '../ui/component/meta_line.dart';
import 'album_detail_view_model.dart';
import 'album_hero_marks.dart';
import 'album_release_date.dart';
import 'album_scrapbook_page.dart';
import 'detail_page.dart';
import 'detail_play.dart';
import 'detail_strings.dart';
import 'detail_track_menu.dart';
import 'detail_track_rows.dart';
import 'release_kind_labels.dart';
import 'scrapbook_focus.dart';

/// The album page in the desktop shell (owner 2026-12-03; Android AlbumDesktopOverview): the track list
/// has the page; there is no scrapbook until a song is clicked. A click selects the song and opens the
/// scrapbook beside the list, scrolled to that song's pieces; the scrapbook scrolls on its own and closes
/// with its button. A double click plays; a right click (or a long press) opens the song's menu.
class AlbumDesktopPage extends ConsumerStatefulWidget {
  const AlbumDesktopPage({super.key, required this.state, required this.coverUrl, required this.artistLinkTap});

  /// Persisted flag in [keyValueStoreProvider] (matches Android `DesktopAlbumHintStore.KEY_SHOWN`).
  static const String hintShownKey = 'desktop_album_hint_shown';

  final AlbumDetailContent state;
  final String? coverUrl;

  /// The header artist name's tap (the one page, or a menu of links), null without a page.
  final void Function(Rect anchor)? artistLinkTap;

  @override
  ConsumerState<AlbumDesktopPage> createState() => _AlbumDesktopPageState();
}

class _AlbumDesktopPageState extends ConsumerState<AlbumDesktopPage> with TickerProviderStateMixin {
  /// The song the scrapbook brings into view; cleared once it has.
  final ValueNotifier<ScrapbookFocus?> _focus = ValueNotifier(null);

  /// The scrapbook is past its swipe-in, always (it has its own room here, never a page to swipe to).
  final ValueNotifier<double> _page = ValueNotifier(1);

  /// 0 = no scrapbook, 1 = the scrapbook beside the list (the standard spatial spring).
  late final SpringValue _open = SpringValue(vsync: this, initial: 0, spring: YoinSprings.standardDefaultSpatial);
  bool _scrapbookOpen = false;
  MediaId? _selected;

  AlbumDetailContent get _state => widget.state;

  @override
  void dispose() {
    _focus.dispose();
    _page.dispose();
    _open.dispose();
    super.dispose();
  }

  void _setOpen(bool open) {
    if (open == _scrapbookOpen && _open.value == (open ? 1 : 0)) return;
    setState(() => _scrapbookOpen = open);
    final target = open ? 1.0 : 0.0;
    if (MediaQuery.disableAnimationsOf(context)) {
      _open.snapTo(target);
    } else {
      _open.animateTo(target);
    }
  }

  /// A click: the song is selected and the scrapbook opens on its pieces.
  void _select(MediaId songId) {
    setState(() => _selected = songId);
    _viewInScrapbook(ScrapbookFocus(songId, DateTime.now()));
  }

  void _viewInScrapbook(ScrapbookFocus focus) {
    if (!mounted) return;
    _focus.value = focus;
    _setOpen(true);
  }

  void _play(int index) => playFromDetail(
    DetailPlayer.widget(ref),
    _state.tracks,
    startIndex: index,
    context: albumPlaybackContext(_state.album),
  );

  @override
  Widget build(BuildContext context) {
    final album = _state.album;
    final strings = DetailStrings.of(context);
    final tracks = _state.tracks;
    final canFavorite = ref.watch(activeSourceProvider).value?.capabilities.contains(Capability.favorites) ?? false;
    final songIds = [album.id, for (final t in tracks) t.id];
    final title = ReleaseMarks.nameWithoutKindSuffix(
      albumTitleWithoutVersion(album.name, album.version),
      album.releaseType,
    );
    final rows = <Widget>[];
    int? disc;
    for (final (i, track) in tracks.indexed) {
      if (_state.isMultiDisc && track.discNumber != null && track.discNumber != disc) {
        rows.add(DiscHeading(track.discNumber!, first: disc == null, key: ValueKey('disc-${track.discNumber}')));
        disc = track.discNumber;
      }
      rows.add(
        Builder(
          key: ValueKey('${track.id}#$i'),
          builder: (rowContext) => AlbumTrackRow(
            track: track,
            index: i,
            featArtist: _state.featArtistOf(track),
            showHeart: canFavorite,
            selected: _scrapbookOpen && _selected == track.id,
            onTap: () => _select(track.id),
            onDoubleTap: () => _play(i),
            onLongPress: () => openTrackMenu(
              rowContext,
              track,
              onAlbumPage: true,
              onViewInScrapbook: (id) => _viewInScrapbook(ScrapbookFocus(id, DateTime.now())),
            ),
          ),
        ),
      );
    }
    return LayoutBuilder(
      builder: (context, constraints) {
        final scrapbookWidth = desktopScrapbookWidth(constraints.maxWidth);
        final list = CustomScrollView(
          slivers: [
            SliverPadding(
              padding: const EdgeInsetsDirectional.only(
                start: DesktopShellTokens.albumListStart,
                end: DesktopShellTokens.albumListEnd,
              ),
              sliver: SliverList.list(
                children: [
                  _Hero(state: _state, coverUrl: widget.coverUrl),
                  Padding(
                    padding: const EdgeInsetsDirectional.only(
                      start: DesktopShellTokens.albumCountInset,
                      bottom: DesktopShellTokens.albumCountBottom,
                    ),
                    child: TrackCountLine(
                      count: _state.trackCount,
                      totalSec: _state.totalDurationSec,
                      showDuration: tracks.isNotEmpty,
                    ),
                  ),
                  ...rows,
                  if (album.parsedReleaseDate case final date? when tracks.isNotEmpty)
                    AlbumReleaseDateLine(date, key: const ValueKey('album-release-date')),
                  const SizedBox(height: DesktopShellTokens.albumHintBottomInset),
                ],
              ),
            ),
          ],
        );
        // The header spans the page (the page's Play ▾ / Shuffle sit at its end); the list and the
        // scrapbook share what is under it.
        final header = Padding(
          padding: const EdgeInsetsDirectional.only(
            start: DesktopShellTokens.albumListStart,
            top: DesktopShellTokens.albumListTop,
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              // A View in Scrapbook from elsewhere (a song sheet, Now Playing's Manage in Scrapbook).
              ScrapbookFocusTaker(songIds: songIds, onTake: _viewInScrapbook),
              _Header(
                title: title,
                meta: [
                  if (album.artist?.trim().isNotEmpty ?? false)
                    MetaPlain(album.artist!, onTap: widget.artistLinkTap, onTapLabel: strings.albumGoToArtist),
                  MetaKind(
                    album.releaseType == null
                        ? strings.albumKind
                        : releaseKindLabel(strings, ReleaseMarks.headerKind(album.releaseType)),
                  ),
                  if (albumHeaderDate(album.parsedReleaseDate, album.year) case final date?) MetaPlain(date),
                ],
              ),
            ],
          ),
        );
        return Stack(
          fit: StackFit.expand,
          children: [
            AnimatedBuilder(
              animation: _open.animation,
              builder: (context, _) {
                final o = _open.value.clamp(0.0, 1.0);
                final shown = o > 0.001 || _scrapbookOpen;
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    header,
                    Expanded(
                      child: Row(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          Expanded(child: list),
                          if (shown)
                            ClipRect(
                              child: SizedBox(
                                width: scrapbookWidth * o,
                                child: OverflowBox(
                                  alignment: AlignmentDirectional.centerStart,
                                  minWidth: scrapbookWidth,
                                  maxWidth: scrapbookWidth,
                                  child: Opacity(
                                    opacity: o,
                                    child: _ScrapbookRoom(
                                      album: album,
                                      coverUrl: widget.coverUrl,
                                      page: _page,
                                      focus: _focus,
                                      onClose: () => _setOpen(false),
                                    ),
                                  ),
                                ),
                              ),
                            ),
                        ],
                      ),
                    ),
                  ],
                );
              },
            ),
            Align(
              alignment: Alignment.bottomCenter,
              child: Padding(
                padding: const EdgeInsets.only(bottom: DesktopShellTokens.albumHintBottomInset),
                child: _AlbumDesktopHint(ready: tracks.isNotEmpty),
              ),
            ),
          ],
        );
      },
    );
  }
}

/// Back, the album's name and its line (artist · kind · date), above the list.
class _Header extends StatelessWidget {
  const _Header({required this.title, required this.meta});

  final String title;
  final List<MetaGroup> meta;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsetsDirectional.only(
        end: DesktopShellTokens.albumHeaderEnd,
        bottom: DesktopShellTokens.albumHeaderBottom,
      ),
      child: Row(
        children: [
          const DetailBackButton(),
          const SizedBox(width: DesktopShellTokens.albumHeaderBackGap),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: [
                DetailTitle(title),
                MetaLine(groups: meta, style: theme.textTheme.bodyMedium),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// The cover and the album's own blocks (score, last play, comment) above the list, scrolling with it:
/// side by side where the list is wide, under a smaller cover where it is narrow (the panel and the
/// scrapbook both open).
class _Hero extends StatelessWidget {
  const _Hero({required this.state, required this.coverUrl});

  final AlbumDetailContent state;
  final String? coverUrl;

  @override
  Widget build(BuildContext context) {
    final album = state.album;
    final name = albumTitleWithoutVersion(album.name, album.version);
    return Padding(
      padding: const EdgeInsets.only(bottom: DesktopShellTokens.albumHeroBottom),
      child: LayoutBuilder(
        builder: (context, constraints) {
          final stacked = constraints.maxWidth < DesktopShellTokens.albumHeroRowMinWidth;
          final cover = CoverArt(
            cover: album.coverArt,
            size: stacked ? DesktopShellTokens.albumCoverStacked : DesktopShellTokens.albumCover,
            radius: DesktopShellTokens.albumCoverRadius,
            requestSize: DesktopShellTokens.albumCoverRequest,
          );
          final blocks = AlbumHeroMetaBlocks(albumId: album.id, albumName: name, coverUrl: coverUrl, stacked: stacked);
          if (stacked) {
            return Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                cover,
                const SizedBox(height: DesktopShellTokens.albumHeroGap),
                blocks,
              ],
            );
          }
          return Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              cover,
              const SizedBox(width: DesktopShellTokens.albumHeroRowGap),
              Flexible(
                child: ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: DesktopShellTokens.albumBlocksMaxWidth),
                  child: blocks,
                ),
              ),
            ],
          );
        },
      ),
    );
  }
}

/// The scrapbook's own room beside the list: it scrolls on its own and closes with its button.
class _ScrapbookRoom extends StatelessWidget {
  const _ScrapbookRoom({
    required this.album,
    required this.coverUrl,
    required this.page,
    required this.focus,
    required this.onClose,
  });

  final Album album;
  final String? coverUrl;
  final ValueNotifier<double> page;
  final ValueNotifier<ScrapbookFocus?> focus;
  final VoidCallback onClose;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsetsDirectional.only(
        end: DesktopShellTokens.scrapbookInset,
        bottom: DesktopShellTokens.scrapbookInset,
        top: DesktopShellTokens.scrapbookInset,
      ),
      child: ClipRRect(
        borderRadius: BorderRadius.circular(DesktopShellTokens.roomCorner),
        child: ColoredBox(
          color: colors.surfaceContainerLow.withValues(alpha: DesktopShellTokens.scrapbookAlpha),
          child: Stack(
            fit: StackFit.expand,
            children: [
              AlbumScrapbookPage(album: album, coverUrl: coverUrl, page: page, focus: focus),
              PositionedDirectional(
                top: DesktopShellTokens.scrapbookCloseInset,
                end: DesktopShellTokens.scrapbookCloseInset,
                child: IconButton.filledTonal(
                  key: const ValueKey('desktop-scrapbook-close'),
                  tooltip: DesktopStrings.of(context).closeScrapbook,
                  onPressed: onClose,
                  icon: const Icon(YoinSymbols.close, size: DesktopShellTokens.scrapbookCloseIcon),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// The one-time album hint (D8, desktopApp `AlbumPage.kt` / Android `AlbumDesktopOverview.kt`):
/// an inverse-surface pill that rises in at the bottom centre the first time a non-empty album
/// page opens, stays for [DesktopShellTokens.albumHintMs] (3 s), and fades out without repeating.
class _AlbumDesktopHint extends ConsumerStatefulWidget {
  const _AlbumDesktopHint({required this.ready});

  final bool ready;

  @override
  ConsumerState<_AlbumDesktopHint> createState() => _AlbumDesktopHintState();
}

class _AlbumDesktopHintState extends ConsumerState<_AlbumDesktopHint> with TickerProviderStateMixin {
  late final SpringValue _move = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
  late final SpringValue _alpha = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultEffects);
  Timer? _timer;
  bool _checked = false;
  bool _mounted = false;
  bool _visible = false;

  @override
  void initState() {
    super.initState();
    _alpha.animation.addStatusListener(_onAlphaStatus);
    if (widget.ready) unawaited(_maybeShow());
  }

  @override
  void didUpdateWidget(_AlbumDesktopHint oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.ready && !oldWidget.ready) unawaited(_maybeShow());
  }

  Future<void> _maybeShow() async {
    if (_checked || !widget.ready) return;
    _checked = true;
    String? shown;
    try {
      final store = ref.read(keyValueStoreProvider);
      shown = await store.read(AlbumDesktopPage.hintShownKey);
      if (shown == '1') return;
      unawaited(store.write(AlbumDesktopPage.hintShownKey, '1'));
    } catch (_) {
      // Isolated tests without keyValueStoreProvider still show once in memory.
    }
    if (!mounted) return;
    final reduced = MediaQuery.disableAnimationsOf(context);
    setState(() {
      _mounted = true;
      _visible = true;
    });
    if (reduced) {
      _move.snapTo(1);
      _alpha.snapTo(1);
    } else {
      _move.spring = YoinSprings.defaultSpatial;
      _move.animateTo(1);
      _alpha.animateTo(1);
    }
    _timer?.cancel();
    _timer = Timer(const Duration(milliseconds: DesktopShellTokens.albumHintMs), _hide);
  }

  void _hide() {
    _timer?.cancel();
    if (!mounted || !_visible) return;
    _visible = false;
    if (MediaQuery.disableAnimationsOf(context)) {
      _move.snapTo(0);
      _alpha.snapTo(0);
      setState(() => _mounted = false);
    } else {
      _move.spring = YoinSprings.standardDefaultSpatial;
      _move.animateTo(0);
      _alpha.animateTo(0);
    }
  }

  void _onAlphaStatus(AnimationStatus status) {
    if (status != AnimationStatus.completed || _visible || !_mounted) return;
    if (_alpha.value > 0.01) return;
    if (mounted) setState(() => _mounted = false);
  }

  @override
  void dispose() {
    _timer?.cancel();
    _alpha.animation.removeStatusListener(_onAlphaStatus);
    _move.dispose();
    _alpha.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    if (!_mounted) return const SizedBox.shrink();
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final desktopStrings = DesktopStrings.of(context);
    final reduced = MediaQuery.disableAnimationsOf(context);
    final pill = Semantics(
      liveRegion: true,
      child: Material(
        key: const ValueKey('desktop-album-hint'),
        color: colors.inverseSurface,
        elevation: DesktopShellTokens.albumHintElevation,
        shape: const RoundedRectangleBorder(
          borderRadius: BorderRadius.all(Radius.circular(DesktopShellTokens.albumHintCorner)),
        ),
        child: Padding(
          padding: const EdgeInsets.symmetric(
            horizontal: DesktopShellTokens.albumHintHorizontal,
            vertical: DesktopShellTokens.albumHintVertical,
          ),
          child: Text(
            desktopStrings.albumHint,
            style: theme.textTheme.bodyMedium!.copyWith(
              color: colors.onInverseSurface,
              fontWeight: FontWeight.w500,
              fontVariations: const [FontVariation.weight(500)],
            ),
          ),
        ),
      ),
    );
    return IgnorePointer(
      child: reduced
          ? pill
          : AnimatedBuilder(
              animation: Listenable.merge([_move.animation, _alpha.animation]),
              builder: (context, child) => Opacity(
                opacity: _alpha.value.clamp(0.0, 1.0),
                child: FractionalTranslation(
                  translation: Offset(0, 0.5 * (1 - _move.value)),
                  child: child,
                ),
              ),
              child: pill,
            ),
    );
  }
}
