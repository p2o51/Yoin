import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/release/release_marks.dart';
import '../detail/detail_strings.dart';
import '../detail/release_kind_labels.dart';
import '../detail/detail_routes.dart';
import '../theme/tokens.dart';
import '../ui/adaptive/yoin_window_info.dart';
import '../ui/component/expressive_segment_chip.dart';
import '../ui/component/seam/seam.dart';
import '../ui/component/yoin_dropdown_menu.dart';
import '../ui/component/yoin_fast_scroller.dart';
import '../ui/component/yoin_loading_indicator.dart';
import 'library_sort.dart';
import 'library_strings.dart';
import 'library_view_model.dart';

/// Physics for every Library view: clamping, always scrollable (pull to
/// refresh arrives as overscroll even on short content).
const libraryScrollPhysics = AlwaysScrollableScrollPhysics(parent: ClampingScrollPhysics());

/// Bottom padding so rows clear the floating bar (108 + nav inset; 16 + inset on a landscape handset).
double libraryBottomPadding(BuildContext context) {
  final inset = MediaQuery.paddingOf(context).bottom;
  return (YoinWindowInfo.of(context).isCompactHeight ? 16 : LibraryTokens.bottomGroupPadding) + inset;
}

/// Records the open (Recents) and pushes the detail page.
void openLibraryItem(BuildContext context, WidgetRef ref, LibraryItem item) {
  ref.read(libraryViewModelProvider.notifier).recordOpened(item);
  switch (item) {
    case LibraryArtistItem(:final artist):
      DetailRoutes.openArtist(context, artist.id, name: artist.name);
    case LibraryAlbumItem(:final album):
      DetailRoutes.openAlbum(context, album.id, preview: album);
    case LibraryPlaylistItem(:final playlist):
      DetailRoutes.openPlaylist(context, playlist.id, preview: playlist);
  }
}

String librarySortLabel(LibraryStrings s, LibrarySort sort) => switch (sort) {
  LibrarySort.recents => s.sortRecents,
  LibrarySort.recentlyAdded => s.sortRecentlyAdded,
  LibrarySort.alphabetical => s.sortAlphabetical,
  LibrarySort.creator => s.sortCreator,
};

/// The fast-scroller marks of a sorted view, labels in the app's language.
List<FastScrollMark> libraryMarks(LibraryStrings s, List<FastScrollSection> sections) => [
  for (final section in sections)
    switch (section.label) {
      LetterLabel(:final letter) => FastScrollMark(bubble: letter, tick: letter, startIndex: section.startIndex),
      MonthLabel(:final year, :final month, :final tickIsMonth) => FastScrollMark(
        bubble: s.yearMonth(year, month),
        tick: tickIsMonth ? s.shortMonth(month) : '$year',
        startIndex: section.startIndex,
      ),
      RecentsLabel(:final bucket) => () {
        final text = switch (bucket) {
          RecentsBucket.today => s.recentsToday,
          RecentsBucket.thisWeek => s.recentsThisWeek,
          RecentsBucket.thisMonth => s.recentsThisMonth,
          RecentsBucket.notOpened => s.recentsNotOpened,
        };
        return FastScrollMark(bubble: text, tick: text, startIndex: section.startIndex);
      }(),
    },
];

/// The sort row (LibrarySortRow): the order's label + sort glyph; tap opens
/// the menu of offered orders, the active one checked.
class LibrarySortRow extends ConsumerWidget {
  const LibrarySortRow({super.key, required this.tab, required this.sort});

  final LibraryTab tab;
  final LibrarySort sort;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = LibraryStrings.of(context);
    final theme = Theme.of(context);
    return Align(
      alignment: AlignmentDirectional.centerStart,
      child: Transform.translate(
        offset: const Offset(-LibraryTokens.sortRowPressBleed, 0),
        child: Builder(
          builder: (anchorContext) => Semantics(
            button: true,
            label: strings.sortAction,
            child: InkWell(
              customBorder: RoundedSuperellipseBorder(borderRadius: BorderRadius.circular(12)),
              onTap: () async {
                final chosen = await showYoinDropdownMenu<LibrarySort>(
                  context: anchorContext,
                  anchor: globalRectOf(anchorContext),
                  items: [
                    for (final option in librarySortOptions(tab))
                      YoinMenuItem(value: option, label: librarySortLabel(strings, option), checked: option == sort),
                  ],
                );
                if (chosen != null) await ref.read(libraryViewModelProvider.notifier).selectSort(tab, chosen);
              },
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: 48),
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: LibraryTokens.sortRowPressBleed, vertical: 10),
                  // The label and its glyph fade into the chrome seam like text.
                  child: SeamFade(
                    fontSize: theme.textTheme.labelLarge?.fontSize ?? 14,
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Text(
                          librarySortLabel(strings, sort),
                          style: theme.textTheme.labelLarge?.copyWith(color: theme.colorScheme.onSurface),
                        ),
                        const SizedBox(width: 6),
                        Icon(YoinSymbols.sort, size: 18, color: theme.colorScheme.onSurfaceVariant),
                      ],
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

/// Albums' kind filter (Android AlbumsTabContent's ExpressiveSegmentedTabs; the artist page's chips): All /
/// Albums / Singles & EPs / Compilations, only the kinds the shelf holds, scrolling sideways when narrow.
class LibraryKindFilterRow extends StatelessWidget {
  const LibraryKindFilterRow({super.key, required this.filters, required this.selected, required this.onSelect});

  final List<ReleaseKindFilter> filters;
  final ReleaseKindFilter selected;
  final ValueChanged<ReleaseKindFilter> onSelect;

  @override
  Widget build(BuildContext context) {
    final strings = DetailStrings.of(context);
    return SeamFade(
      fontSize: Theme.of(context).textTheme.labelLarge?.fontSize ?? 14,
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        clipBehavior: Clip.none,
        child: Row(
          spacing: LibraryTokens.chipGap,
          children: [
            for (final f in filters)
              ExpressiveSegmentChip(
                key: ValueKey('library-kind-${f.name}'),
                label: releaseKindFilterLabel(strings, f),
                selected: f == selected,
                onTap: () => onSelect(f),
              ),
          ],
        ),
      ),
    );
  }
}

/// Songs' foot while more can follow: the spinner, or Retry after a page failed (LibrarySongsFoot).
class LibrarySongsFoot extends StatelessWidget {
  const LibrarySongsFoot({super.key, required this.more, required this.onRetry});

  final SongsMore more;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 12),
    child: Center(
      child: more == SongsMore.failed
          ? IconButton(
              tooltip: LibraryStrings.of(context).errorRetry,
              // Retry's symbol (Android YoinRetrySymbol): refresh stays with reading again.
              icon: const Icon(YoinSymbols.replay),
              onPressed: onRetry,
            )
          : const YoinLoadingIndicator(size: 40),
    ),
  );
}
