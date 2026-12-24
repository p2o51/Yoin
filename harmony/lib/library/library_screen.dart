import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../app/providers.dart';
import '../desktop/desktop_layout.dart' show DesktopShellScope;
import '../desktop/desktop_strings.dart';
import '../l10n/strings.dart';
import '../playback/playback_controller.dart';
import '../settings/account_reconnect.dart';
import '../settings/settings_screen.dart';
import '../shell/desktop_shortcuts.dart';
import '../shell/shell_state.dart';
import '../shell/yoin_section.dart';
import '../theme/tokens.dart';
import '../ui/component/doodle/empty_doodles.dart';
import '../ui/component/seam/chrome_seam.dart';
import '../ui/component/error_diagnostics.dart';
import '../ui/component/spring_cross_fade.dart';
import '../ui/component/user_message.dart';
import '../ui/component/yoin_loading_indicator.dart';
import '../ui/component/yoin_pull_to_refresh.dart';
import '../data/inbox/inbox_providers.dart';
import '../inbox/inbox_pane.dart';
import '../inbox/inbox_strings.dart';
import '../data/inbox/inbox_models.dart';
import '../detail/detail_strings.dart';
import '../detail/release_kind_labels.dart';
import 'library_collection.dart';
import 'library_collection_view.dart';
import 'library_filter_row.dart';
import 'library_tab_chip.dart';
import 'library_search.dart';
import 'library_search_view.dart';
import 'library_strings.dart';
import 'library_view_model.dart';
import 'library_stores.dart';
import 'playlist_writes.dart';

/// Library root (RootSection; Android LibraryScreen, Compact): search pill
/// + settings, the chip row, and the selected view under pull to refresh.
/// Root back is never intercepted.
class LibraryScreen extends ConsumerStatefulWidget {
  const LibraryScreen({super.key});

  @override
  ConsumerState<LibraryScreen> createState() => _LibraryScreenState();
}

class _LibraryScreenState extends ConsumerState<LibraryScreen> {
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted && ref.read(shellSectionProvider) == YoinSection.library) {
        ref.read(libraryViewModelProvider.notifier).onShown();
      }
    });
  }

  void _openSettings() => openSettings(context);

  /// The search pill: Ctrl+K opens the search from it, like a tap.
  final GlobalKey _pillKey = GlobalKey(debugLabel: 'library search pill');

  void _openSearchFromPill() {
    final box = _pillKey.currentContext?.findRenderObject() as RenderBox?;
    if (box == null || !box.hasSize || !box.attached) return;
    openLibrarySearch(context, _SearchHeader.padding.deflateRect(box.localToGlobal(Offset.zero) & box.size));
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(libraryViewModelProvider);
    final vm = ref.read(libraryViewModelProvider.notifier);
    ref.listen(shellSectionProvider, (_, section) {
      if (section == YoinSection.library) {
        vm.onShown();
      } else {
        vm.onHidden();
      }
    });
    ref.listen(librarySearchRequestsProvider, (_, _) => _openSearchFromPill());
    ref.listen(libraryViewModelProvider.select((s) => s is LibraryContent ? s.notice : null), (previous, notice) {
      if (notice == null || notice.serial == previous?.serial) return;
      final strings = LibraryStrings.of(context);
      // The failure's own line first (connectivity, the server's words), else the view's.
      ref
          .read(playbackControllerProvider.notifier)
          .showMessage(userMessageText(context, notice.error, _tabError(strings, notice.tab)));
    });
    final colors = Theme.of(context).colorScheme;
    return DecoratedBox(
      // ExpressivePageBackground, no accent on Library.
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: [colors.surfaceContainer, colors.surface, colors.surfaceContainerLow],
        ),
      ),
      child: SafeArea(
        bottom: false,
        child: Column(
          children: [
            // The desktop shell has one search, in its title row, and Settings there too (YOI-93): no pill. There
            // the Library page is the Library panel's full screen: its title heads it, Exit full screen at its end.
            if (DesktopShellScope.of(context))
              const _DesktopHead()
            else
              _SearchHeader(key: _pillKey, onSettings: _openSettings),
            Expanded(
              child: SpringCrossFade(
                childKey: state.runtimeType,
                child: switch (state) {
                  LibraryLoading() => const Center(child: YoinLoadingIndicator()),
                  LibraryNoAccount() => const _ConnectPrompt(),
                  LibraryError(:final error, :final diagnostics) => _ErrorPrompt(
                    error: error,
                    diagnostics: diagnostics,
                    onSettings: _openSettings,
                  ),
                  LibraryContent() => _Content(state: state),
                },
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// The full-screen Library's head in the desktop shell (the Mac's): its title; the shell puts Exit full
/// screen at the end.
class _DesktopHead extends StatelessWidget {
  const _DesktopHead();

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return SizedBox(
      height: DesktopShellTokens.libraryPageHead,
      child: Padding(
        padding: const EdgeInsetsDirectional.only(start: DesktopShellTokens.libraryPageTitleStart),
        child: Align(
          alignment: AlignmentDirectional.centerStart,
          child: Text(
            DesktopStrings.of(context).libraryTitle,
            style: theme.textTheme.headlineSmall!.copyWith(
              color: theme.colorScheme.onSurface,
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
      ),
    );
  }
}

String _tabError(LibraryStrings s, LibraryTab tab) => switch (tab) {
  LibraryTab.all => s.errorLoadLibrary,
  LibraryTab.artists => s.errorLoadArtists,
  LibraryTab.albums => s.errorLoadAlbums,
  LibraryTab.songs => s.errorLoadSongs,
  LibraryTab.playlists => s.errorLoadPlaylists,
  LibraryTab.favorites => s.errorLoadFavorites,
};

/// The search pill (56, full radius, surfaceContainerHighest) with the gear at its end.
class _SearchHeader extends StatelessWidget {
  const _SearchHeader({super.key, required this.onSettings});

  static const padding = EdgeInsets.fromLTRB(16, 8, 16, 8);

  final VoidCallback onSettings;

  @override
  Widget build(BuildContext context) {
    final strings = LibraryStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: padding,
      child: Builder(
        builder: (pillContext) => Material(
          color: colors.surfaceContainerHighest,
          shape: const StadiumBorder(),
          clipBehavior: Clip.antiAlias,
          child: InkWell(
            onTap: () {
              final box = pillContext.findRenderObject()! as RenderBox;
              openLibrarySearch(context, box.localToGlobal(Offset.zero) & box.size);
            },
            child: SizedBox(
              height: 56,
              child: Row(
                children: [
                  const SizedBox(width: 16),
                  Icon(YoinSymbols.search, color: colors.onSurfaceVariant),
                  const SizedBox(width: 16),
                  Expanded(
                    // A query kept from a result opened in the detail column
                    // shows here, so the search is visibly one tap away.
                    child: Consumer(
                      builder: (context, ref, _) {
                        final kept = ref.watch(librarySearchProvider.select((st) => st.query.trim()));
                        return Text(
                          kept.isEmpty ? strings.searchPlaceholder : kept,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: text.bodyLarge?.copyWith(
                            color: kept.isEmpty ? colors.onSurfaceVariant : colors.onSurface,
                          ),
                        );
                      },
                    ),
                  ),
                  IconButton(
                    tooltip: strings.cdSettings,
                    icon: Icon(YoinSymbols.settings, color: colors.onSurfaceVariant),
                    onPressed: onSettings,
                  ),
                  const SizedBox(width: 4),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _Content extends ConsumerStatefulWidget {
  const _Content({required this.state});

  final LibraryContent state;

  @override
  ConsumerState<_Content> createState() => _ContentState();
}

class _ContentState extends ConsumerState<_Content> {
  /// The Inbox chip's split pill (YOI-92): All, then each kind its entries are, while two or more.
  LibraryTabParts? _inboxParts(BuildContext context) {
    ref.watch(inboxRevisionProvider);
    final repository = ref.watch(inboxRepositoryProvider);
    final kinds = inboxKindsOffered([
      for (final i in repository.items) i.entry.kind,
      for (final e in repository.archived) e.kind,
    ]);
    if (kinds.isEmpty) return null;
    final s = LibraryStrings.of(context);
    final picked = inboxKindShown(ref);
    return LibraryTabParts(
      labels: [
        s.searchFilterAll,
        for (final kind in kinds)
          switch (kind) {
            InboxKind.song => s.tabSongs,
            InboxKind.album => s.tabAlbums,
            InboxKind.playlist => s.tabPlaylists,
            InboxKind.artist => s.tabArtists,
            InboxKind.image => s.partImages,
          },
      ],
      selected: picked == null ? 0 : kinds.indexOf(picked) + 1,
      onSelect: (i) => ref.read(libraryInboxKindProvider.notifier).set(i == 0 ? null : kinds[i - 1]),
      keys: ['library-part-inbox-all', for (final kind in kinds) 'library-part-inbox-${kind.name}'],
    );
  }

  LibraryContent? _modelOf;
  late LibraryCollectionModel _model;

  /// The cells, worked out again only when the state changes.
  LibraryCollectionModel get _collection {
    if (!identical(_modelOf, widget.state)) {
      _modelOf = widget.state;
      _model = libraryCollection(widget.state);
    }
    return _model;
  }

  /// The Inbox's pull is reading: the indicator rests until this falls.
  bool _inboxRefreshing = false;

  Future<void> _refreshInbox() async {
    setState(() => _inboxRefreshing = true);
    // The indicator lets go when this falls: it has to have seen it up, even with nothing to read.
    await WidgetsBinding.instance.endOfFrame;
    if (!mounted) return;
    try {
      await ref.read(shareToInboxProvider).enrichPending(force: true);
      if (mounted) ref.read(inboxCoordinatorProvider).matchAllMissing();
    } catch (e) {
      debugPrint('inbox: refresh failed: ${e.runtimeType}');
    } finally {
      if (mounted) setState(() => _inboxRefreshing = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final state = widget.state;
    final vm = ref.read(libraryViewModelProvider.notifier);
    final layout = ref.watch(libraryLayoutProvider);
    final layoutNotifier = ref.read(libraryLayoutProvider.notifier);
    final canAddPlaylists = playlistAbilities(ref.watch(activeSourceProvider).value).canAdd;
    final colors = Theme.of(context).colorScheme;
    final inboxOn = ref.watch(libraryInboxChipProvider) && ref.watch(libraryInboxOnProvider);
    final inboxStrings = InboxStrings.of(context);
    return Column(
      children: [
        LibraryFilterRow(
          tabs: state.availableTabs,
          selected: state.selected,
          onSelect: vm.selectTab,
          parts: (tab) => _parts(context, tab, state, vm),
          // The Inbox, Library's first chip (docs/design.md › Inbox).
          inbox: !ref.watch(libraryInboxChipProvider)
              ? null
              : LibraryInboxChip(
                  label: inboxStrings.tab,
                  selected: inboxOn,
                  full: ref.watch(inboxFullProvider),
                  fullLabel: inboxStrings.fullBadge,
                  onSelectedChange: ref.read(libraryInboxOnProvider.notifier).set,
                  onFullTap: () => openInboxCapacity(context),
                  parts: _inboxParts(context),
                ),
        ),
        const SizedBox(height: 4),
        Expanded(
          // Items dissolve (artwork) and fade (text) into the chips above
          // instead of being cut at the views' top edge, in the user's style.
          child: ChromeSeam(
            background: SeamBackground([colors.surfaceContainer, colors.surface, colors.surfaceContainerLow]),
            // Artwork near the bar opens into the bottom field, in every view.
            field: true,
            // Android's librarySurface: the two cross-fade.
            child: SpringCrossFade(
              childKey: inboxOn,
              child: inboxOn
                  // The Inbox in the collection's place; a pull reads unread links again.
                  ? YoinPullToRefresh(
                      key: const ValueKey('library-pull-inbox'),
                      refreshing: _inboxRefreshing,
                      onRefresh: _refreshInbox,
                      // Fading out, it holds still and the system's Paste button over it goes at once.
                      child: Consumer(
                        builder: (context, ref, child) =>
                            TickerMode(enabled: ref.watch(libraryInboxOnProvider), child: child!),
                        child: const InboxPane(),
                      ),
                    )
                  : YoinPullToRefresh(
                      key: const ValueKey('library-pull-collection'),
                      refreshing: state.isRefreshing,
                      onRefresh: vm.refresh,
                      // One collection; the chips filter it (Android LibraryCollection, #436).
                      child: LibraryCollectionView(
                        state: state,
                        model: _collection,
                        layout: layout,
                        onLayoutChange: layoutNotifier.choose,
                        animateLayout: layoutNotifier.chosen,
                        canCreatePlaylist: canAddPlaylists,
                      ),
                    ),
            ),
          ),
        ),
      ],
    );
  }
}

/// A view's own sub-views for the chip row's split pill (YOI-92, Android rememberLibraryTabParts): Playlists'
/// All | By You (while mixed), Albums' kinds and Favorites' groups (while two or more). Each is the view model's,
/// kept for the session.
LibraryTabParts? _parts(BuildContext context, LibraryTab tab, LibraryContent state, LibraryViewModel vm) {
  final s = LibraryStrings.of(context);
  switch (tab) {
    case LibraryTab.playlists:
      final byYou = state.playlistsByYou;
      if (!byYou.available) return null;
      return LibraryTabParts(
        labels: [s.searchFilterAll, s.filterByYou],
        selected: byYou.selected ? 1 : 0,
        onSelect: (i) => vm.selectPlaylistsByYou(i == 1),
        keys: const ['library-part-playlists-all', 'library-part-playlists-by-you'],
      );
    case LibraryTab.albums:
      final kinds = state.albumKindFilters;
      if (kinds.isEmpty) return null;
      final detail = DetailStrings.of(context);
      return LibraryTabParts(
        labels: [for (final k in kinds) releaseKindFilterLabel(detail, k)],
        selected: kinds.indexOf(state.activeAlbumKindFilter).clamp(0, kinds.length - 1),
        onSelect: (i) => vm.selectAlbumKindFilter(kinds[i]),
        keys: [for (final k in kinds) 'library-kind-${k.name}'],
      );
    case LibraryTab.favorites:
      final sections = state.favoritesSectionsOffered;
      if (sections.isEmpty) return null;
      final picked = state.activeFavoritesSection;
      return LibraryTabParts(
        labels: [
          s.searchFilterAll,
          for (final section in sections)
            switch (section) {
              LibraryFavoritesSection.artists => s.favoritesSectionArtists,
              LibraryFavoritesSection.albums => s.favoritesSectionAlbums,
              LibraryFavoritesSection.songs => s.favoritesSectionSongs,
            },
        ],
        selected: picked == null ? 0 : sections.indexOf(picked) + 1,
        onSelect: (i) => vm.selectFavoritesSection(i == 0 ? null : sections[i - 1]),
        keys: ['library-part-favorites-all', for (final section in sections) 'library-part-favorites-${section.name}'],
      );
    default:
      return null;
  }
}

class _ConnectPrompt extends StatelessWidget {
  const _ConnectPrompt();

  @override
  Widget build(BuildContext context) {
    final strings = YoinStrings.of(context);
    final libraryStrings = LibraryStrings.of(context);
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(libraryStrings.connectAccountPrompt, style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: 12),
          FilledButton.tonalIcon(
            style: FilledButton.styleFrom(shape: const StadiumBorder(), minimumSize: const Size(0, 56)),
            icon: const Icon(YoinSymbols.add),
            label: Text(strings.setupConnect),
            onPressed: () => openAddAccount(context),
          ),
        ],
      ),
    );
  }
}

/// The page error: the cut cable over the message (bodyLarge,
/// onSurfaceVariant: not alarm red, owner 2026-12-02) + Retry / Settings,
/// then Copy details (LibraryScreen.kt Error).
class _ErrorPrompt extends ConsumerWidget {
  const _ErrorPrompt({required this.error, required this.diagnostics, required this.onSettings});

  final Object error;
  final String diagnostics;
  final VoidCallback onSettings;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = LibraryStrings.of(context);
    final message = error is AccountNeedsReconnectError
        ? strings.accountReconnectNeeded
        : userMessageText(context, error, strings.errorLoadLibrary);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: DoodleTokens.linePaddingH),
      child: EmptyDoodleColumn(
        doodle: EmptyDoodle.offline,
        reserve: DoodleTokens.libraryErrorReserve,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            EmptyStateLine(message),
            const SizedBox(height: 8),
            Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                TextButton(
                  onPressed: () => ref.read(libraryViewModelProvider.notifier).retry(),
                  child: Text(strings.errorRetry),
                ),
                const SizedBox(width: 12),
                TextButton(onPressed: onSettings, child: Text(strings.errorSettings)),
              ],
            ),
            const SizedBox(height: 8),
            CopyDiagnosticsButton(report: diagnostics),
          ],
        ),
      ),
    );
  }
}
