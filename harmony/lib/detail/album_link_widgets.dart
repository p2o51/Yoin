/// Album links on the album page (Android ui/detail/AlbumLink.kt, owner 2026-11-29):
/// the scrapbook's dashed smart hint ([ScrapLinkHintCard]), the quiet linked footer
/// ([ScrapLinkedLine]), and the `▾ 链接到…` searchable picker ([showAlbumLinkPickerSheet]).
library;

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../app/providers.dart';
import '../data/albumlink/album_link_store.dart';
import '../data/albumlink/album_links.dart';
import '../data/model/model.dart';
import '../nowplaying/haptics.dart';
import '../playback/local_ratings.dart';
import '../shell/bar_suppression.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/cover_art.dart';
import '../ui/component/search_clear_button.dart';
import '../ui/component/yoin_dropdown_menu.dart';
import '../ui/component/surface_container_sheet.dart';
import 'album_scrapbook.dart';
import 'album_scrapbook_page.dart' show ScrapbookColors, ScrapbookLayout;
import 'detail_cache.dart';
import 'detail_strings.dart';

/// One row shown in the `▾ 链接到…` picker.
@immutable
final class AlbumLinkPickerRow {
  const AlbumLinkPickerRow({
    required this.albumId,
    required this.name,
    required this.artist,
    this.year,
    this.coverArt,
    required this.notes,
    required this.ratings,
    required this.plays,
    required this.likely,
  });

  final MediaId albumId;
  final String name;
  final String artist;
  final int? year;
  final CoverRef? coverArt;
  final int notes;
  final int ratings;
  final int plays;
  final bool likely;
}

/// The scrapbook's dashed hint card: grows in when it appears and folds away once answered
/// before firing [onLink] or [onDismiss].
class ScrapLinkHintCard extends StatefulWidget {
  const ScrapLinkHintCard({
    super.key,
    required this.piece,
    required this.colors,
    required this.onLink,
    required this.onDismiss,
  });

  final ScrapLinkHint piece;
  final ScrapbookColors colors;
  final ValueChanged<MediaId> onLink;
  final ValueChanged<MediaId> onDismiss;

  @override
  State<ScrapLinkHintCard> createState() => _ScrapLinkHintCardState();
}

class _ScrapLinkHintCardState extends State<ScrapLinkHintCard> with TickerProviderStateMixin {
  late final SpringValue _size = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
  late final SpringValue _alpha = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultEffects);
  bool? _answer;

  @override
  void initState() {
    super.initState();
    _size.animation.addStatusListener(_onStatus);
    _open(1);
  }

  @override
  void didUpdateWidget(ScrapLinkHintCard oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.piece.hint.albumId != widget.piece.hint.albumId) {
      _answer = null;
      _size.snapTo(0);
      _alpha.snapTo(0);
      _open(1);
    }
  }

  void _open(double target) {
    _size.animateTo(target);
    _alpha.animateTo(target);
  }

  // Folded away: the answer goes out.
  void _onStatus(AnimationStatus status) {
    if (status == AnimationStatus.completed && _answer != null && _size.value.abs() <= 0.001) {
      final linked = _answer!;
      final id = widget.piece.hint.albumId;
      if (linked) {
        widget.onLink(id);
      } else {
        widget.onDismiss(id);
      }
    }
  }

  void _decide({required bool link}) {
    if (_answer != null) return;
    _answer = link;
    if (link) {
      YoinHaptics.confirm();
    } else {
      YoinHaptics.tick();
    }
    if (MediaQuery.disableAnimationsOf(context)) {
      if (link) {
        widget.onLink(widget.piece.hint.albumId);
      } else {
        widget.onDismiss(widget.piece.hint.albumId);
      }
      return;
    }
    _open(0);
  }

  @override
  void dispose() {
    _size.dispose();
    _alpha.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final hint = widget.piece.hint;
    final colors = widget.colors;
    final strings = DetailStrings.of(context);
    final theme = Theme.of(context);
    final reduce = MediaQuery.disableAnimationsOf(context);
    final subtitle = [
      hint.name,
      if (hint.artist.trim().isNotEmpty) hint.artist.trim(),
      if (hint.year != null) '${hint.year}',
    ].join(' · ');

    final card = ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: 420),
      child: SizedBox(
        width: double.infinity,
        child: ClipPath(
          clipper: const _HintStickyClipper(),
          child: CustomPaint(
            foregroundPainter: _HintDashedOutline(colors.outline),
            child: Padding(
              padding: const EdgeInsetsDirectional.fromSTEB(18, 16, 12, 8),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Padding(
                        padding: const EdgeInsets.only(top: 2),
                        child: Icon(YoinSymbols.link, size: 18, color: colors.muted),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              strings.albumLinkHint(
                                strings.albumLinkRecords(
                                  notes: hint.notes,
                                  ratings: hint.ratings,
                                  plays: hint.plays,
                                ),
                              ),
                              style: theme.textTheme.bodyLarge?.copyWith(color: theme.colorScheme.onSurface),
                            ),
                            Padding(
                              padding: const EdgeInsets.only(top: 2),
                              child: Text(
                                subtitle,
                                style: theme.textTheme.bodySmall?.copyWith(color: colors.muted),
                                maxLines: 2,
                                overflow: TextOverflow.ellipsis,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                  Padding(
                    padding: const EdgeInsets.only(top: 6),
                    child: Row(
                      mainAxisAlignment: MainAxisAlignment.end,
                      children: [
                        TextButton(
                          onPressed: () => _decide(link: false),
                          style: TextButton.styleFrom(foregroundColor: colors.ink),
                          child: Text(strings.albumLinkDismiss),
                        ),
                        const SizedBox(width: 4),
                        FilledButton.tonal(
                          onPressed: () => _decide(link: true),
                          style: FilledButton.styleFrom(
                            backgroundColor: colors.review,
                            foregroundColor: colors.onReview,
                          ),
                          child: Text(strings.albumLinkAction),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );

    return AnimatedBuilder(
      animation: Listenable.merge([_size.animation, _alpha.animation]),
      child: card,
      builder: (context, child) => ClipRect(
        child: Align(
          alignment: Alignment.topCenter,
          heightFactor: reduce ? 1 : _size.value.clamp(0.0, 1.0),
          child: Opacity(opacity: reduce ? 1 : _alpha.value.clamp(0.0, 1.0), child: child),
        ),
      ),
    );
  }
}

/// Quiet line under the opening naming the linked copies whose records are also displayed (Android
/// ScrapLinkedLine). With [onOpen], a tap opens that copy's scrapbook when one copy is linked, or a menu of
/// the copies when several are; a chevron at its end says so.
class ScrapLinkedLine extends StatelessWidget {
  const ScrapLinkedLine({super.key, required this.piece, required this.colors, this.onOpen});

  final ScrapLinked piece;
  final ScrapbookColors colors;

  /// Opens a linked copy's scrapbook; null: the line is only words.
  final ValueChanged<MediaId>? onOpen;

  Future<void> _tap(BuildContext context, ValueChanged<MediaId> open) async {
    YoinHaptics.tick();
    final copies = piece.copies;
    if (copies.length == 1) {
      open(copies.single.id);
      return;
    }
    final picked = await showYoinDropdownMenu<MediaId>(
      context: context,
      anchor: globalRectOf(context),
      items: [for (final c in copies) YoinMenuItem(value: c.id, label: c.name)],
    );
    if (picked == null) return;
    YoinHaptics.tick();
    open(picked);
  }

  @override
  Widget build(BuildContext context) {
    final strings = DetailStrings.of(context);
    final joined = piece.names.join(strings.albumLinkListSeparator);
    final open = onOpen;
    final canOpen = open != null && piece.copies.isNotEmpty;
    final line = Padding(
      padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 6),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(YoinSymbols.link, size: 14, color: colors.muted),
          const SizedBox(width: 6),
          Flexible(
            child: Text(
              strings.albumLinkedLine(joined),
              style: Theme.of(context).textTheme.bodySmall?.copyWith(color: colors.muted),
            ),
          ),
          if (canOpen) ...[
            const SizedBox(width: 2),
            Icon(YoinSymbols.chevronRight, size: 14, color: colors.muted),
          ],
        ],
      ),
    );
    return ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: 420),
      child: canOpen
          ? Material(
              type: MaterialType.transparency,
              child: Builder(
                builder: (context) => InkWell(
                  borderRadius: BorderRadius.circular(8),
                  onTap: () => unawaited(_tap(context, open)),
                  child: line,
                ),
              ),
            )
          : line,
    );
  }
}

/// Opens the `▾ 链接到…` modal bottom sheet for [album], calling [onPicked] with the chosen copy's id.
Future<void> showAlbumLinkPickerSheet(
  BuildContext context, {
  required Album album,
  required ValueChanged<MediaId> onPicked,
}) => showSurfaceContainerSheet<void>(
  context: context,
  useSafeArea: true,
  builder: (_) => ChromeBarSuppression(
    child: AlbumLinkPickerSheet(album: album, onPicked: onPicked),
  ),
);

/// Searchable sheet listing albums with records in the active account, likely matches first.
class AlbumLinkPickerSheet extends ConsumerStatefulWidget {
  const AlbumLinkPickerSheet({super.key, required this.album, required this.onPicked});

  final Album album;
  final ValueChanged<MediaId> onPicked;

  @override
  ConsumerState<AlbumLinkPickerSheet> createState() => _AlbumLinkPickerSheetState();
}

class _AlbumLinkPickerSheetState extends ConsumerState<AlbumLinkPickerSheet> {
  final TextEditingController _queryController = TextEditingController();
  String _query = '';
  bool _loading = true;
  List<AlbumLinkOption> _options = const [];
  List<AlbumLinkEdge> _edges = const [];
  bool _leaving = false;

  @override
  void initState() {
    super.initState();
    unawaited(_load());
  }

  Future<void> _load() async {
    try {
      final store = await ref.read(memoryStoreProvider.future);
      if (!mounted || store == null) {
        if (mounted) setState(() => _loading = false);
        return;
      }
      final kv = ref.read(keyValueStoreProvider);
      final cache = ref.read(detailCacheProvider);
      final ratings = ref.read(localRatingsProvider);
      final trackAlbums = await readTrackAlbumMap(kv, store);
      final edges = await AlbumLinkStore.shared(kv, store.profileId).edges(provider: widget.album.id.provider);
      final options = await readAlbumLinkOptions(
        provider: widget.album.id.provider,
        memory: store,
        trackRatings: ratings,
        trackAlbums: trackAlbums,
        cachedAlbum: cache.cachedAlbum,
      );
      if (!mounted) return;
      setState(() {
        _edges = edges;
        _options = options;
        _loading = false;
      });
    } catch (_) {
      if (mounted) setState(() => _loading = false);
    }
  }

  List<AlbumLinkPickerRow> _rows() {
    final selfRef = AlbumRef(widget.album.id.provider, widget.album.id.rawId);
    final selfCopy = albumToCopy(widget.album);
    final selfTitles = [
      for (final t in widget.album.tracks)
        if (t.title?.trim().isNotEmpty ?? false) t.title!,
    ];
    final picks = AlbumLinks.pickerRows(
      current: selfRef,
      currentCopy: selfCopy,
      currentTitles: selfTitles,
      candidates: [for (final o in _options) o.candidate],
      edges: _edges,
      query: _query,
    );
    final byRef = {for (final o in _options) o.candidate.ref: o};
    return [
      for (final pick in picks)
        if (byRef[pick.candidate.ref] case final opt?)
          AlbumLinkPickerRow(
            albumId: opt.id,
            name: opt.name,
            artist: opt.artist,
            year: opt.year,
            coverArt: opt.coverArt,
            notes: opt.counts.notes,
            ratings: opt.counts.ratings,
            plays: opt.counts.plays,
            likely: pick.match != AlbumLinkMatch.other,
          ),
    ];
  }

  void _pick(MediaId id) {
    if (_leaving) return;
    _leaving = true;
    YoinHaptics.confirm();
    Navigator.of(context).pop();
    widget.onPicked(id);
  }

  @override
  void dispose() {
    _queryController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final strings = DetailStrings.of(context);
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final rows = _loading ? const <AlbumLinkPickerRow>[] : _rows();
    final likely = rows.where((r) => r.likely).toList();
    final others = rows.where((r) => !r.likely).toList();
    final bottomInset = MediaQuery.viewInsetsOf(context).bottom + MediaQuery.paddingOf(context).bottom;

    return Padding(
      padding: EdgeInsets.only(bottom: bottomInset),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(24, 8, 24, 0),
            child: Semantics(
              header: true,
              child: Text(
                strings.albumLinkPickerTitle,
                style: theme.textTheme.titleMedium?.copyWith(color: scheme.onSurface),
              ),
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(24, 4, 24, 12),
            child: Text(
              strings.albumLinkPickerBody,
              style: theme.textTheme.bodyMedium?.copyWith(color: scheme.onSurfaceVariant),
            ),
          ),
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Container(
              height: 48,
              decoration: BoxDecoration(
                color: scheme.surfaceContainerHighest,
                borderRadius: BorderRadius.circular(999),
              ),
              padding: const EdgeInsetsDirectional.only(start: 16, end: 4),
              child: Row(
                children: [
                  Icon(YoinSymbols.search, size: 20, color: scheme.onSurfaceVariant),
                  const SizedBox(width: 12),
                  Expanded(
                    child: TextField(
                      controller: _queryController,
                      onChanged: (value) => setState(() => _query = value),
                      textInputAction: TextInputAction.search,
                      style: theme.textTheme.bodyLarge?.copyWith(color: scheme.onSurface),
                      decoration: InputDecoration(
                        hintText: strings.albumLinkPickerSearch,
                        hintStyle: theme.textTheme.bodyLarge?.copyWith(color: scheme.onSurfaceVariant),
                        border: InputBorder.none,
                        isCollapsed: true,
                      ),
                    ),
                  ),
                  SearchClearButton(controller: _queryController, onCleared: () => setState(() => _query = '')),
                ],
              ),
            ),
          ),
          if (_loading)
            const Padding(
              padding: EdgeInsets.symmetric(vertical: 32),
              child: Center(child: SizedBox(width: 24, height: 24, child: CircularProgressIndicator(strokeWidth: 2.5))),
            )
          else if (rows.isEmpty)
            Padding(
              padding: const EdgeInsets.fromLTRB(24, 24, 24, 32),
              child: Text(
                _query.trim().isEmpty ? strings.albumLinkPickerEmpty : strings.albumLinkPickerNoMatch,
                style: theme.textTheme.bodyMedium?.copyWith(color: scheme.onSurfaceVariant),
              ),
            )
          else
            ConstrainedBox(
              constraints: const BoxConstraints(maxHeight: 560),
              child: ListView(
                shrinkWrap: true,
                padding: const EdgeInsets.only(top: 8, bottom: 16),
                children: [
                  if (likely.isNotEmpty) ...[
                    _PickerSectionHeader(strings.albumLinkPickerLikely),
                    for (final row in likely) _PickerAlbumRow(row: row, onTap: () => _pick(row.albumId)),
                  ],
                  if (others.isNotEmpty) ...[
                    _PickerSectionHeader(strings.albumLinkPickerOthers),
                    for (final row in others) _PickerAlbumRow(row: row, onTap: () => _pick(row.albumId)),
                  ],
                ],
              ),
            ),
        ],
      ),
    );
  }
}

class _PickerSectionHeader extends StatelessWidget {
  const _PickerSectionHeader(this.label);

  final String label;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(24, 16, 24, 4),
      child: Semantics(
        header: true,
        child: Text(
          label,
          style: theme.textTheme.labelLarge?.copyWith(color: theme.colorScheme.primary),
        ),
      ),
    );
  }
}

class _PickerAlbumRow extends StatelessWidget {
  const _PickerAlbumRow({required this.row, required this.onTap});

  final AlbumLinkPickerRow row;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final strings = DetailStrings.of(context);
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final meta = [
      if (row.artist.trim().isNotEmpty) row.artist.trim(),
      if (row.year != null) '${row.year}',
    ].join(' · ');
    return InkWell(
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 8),
        child: Row(
          children: [
            CoverArt(
              cover: row.coverArt,
              size: 48,
              radius: ShapeTokens.thumb,
            ),
            const SizedBox(width: 14),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    row.name,
                    style: theme.textTheme.bodyLarge?.copyWith(color: scheme.onSurface),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                  if (meta.isNotEmpty)
                    Text(
                      meta,
                      style: theme.textTheme.bodySmall?.copyWith(color: scheme.onSurfaceVariant),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                  Text(
                    strings.albumLinkRecords(
                      notes: row.notes,
                      ratings: row.ratings,
                      plays: row.plays,
                      list: true,
                    ),
                    style: theme.textTheme.bodySmall?.copyWith(color: scheme.primary),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

Path _hintStickyPath(Size size) {
  final body = RoundedSuperellipseBorder(
    borderRadius: BorderRadius.circular(ShapeTokens.card),
  ).getOuterPath(Offset.zero & size);
  const f = ScrapbookLayout.stickyFold;
  final w = size.width, h = size.height;
  final corner = Path()
    ..moveTo(w - f, h)
    ..lineTo(w, h - f)
    ..lineTo(w + f, h - f)
    ..lineTo(w + f, h + f)
    ..lineTo(w - f, h + f)
    ..close();
  return Path.combine(PathOperation.difference, body, corner);
}

class _HintStickyClipper extends CustomClipper<Path> {
  const _HintStickyClipper();

  @override
  Path getClip(Size size) => _hintStickyPath(size);

  @override
  bool shouldReclip(_HintStickyClipper oldClipper) => false;
}

class _HintDashedOutline extends CustomPainter {
  const _HintDashedOutline(this.color);

  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    const width = 1.5, dash = 5.0, gap = 5.0;
    final paint = Paint()
      ..color = color
      ..style = PaintingStyle.stroke
      ..strokeWidth = width;
    for (final metric in _hintStickyPath(size).computeMetrics()) {
      for (var d = 0.0; d < metric.length; d += dash + gap) {
        canvas.drawPath(metric.extractPath(d, math.min(d + dash, metric.length)), paint);
      }
    }
  }

  @override
  bool shouldRepaint(_HintDashedOutline old) => old.color != color;
}
