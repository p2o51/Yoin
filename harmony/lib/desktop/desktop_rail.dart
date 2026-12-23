import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/activity/activity.dart';
import '../data/model/model.dart';
import '../data/search/search_match.dart';
import '../data/search/search_row_match.dart';
import '../home/home_ui_state.dart';
import '../settings/settings_components.dart' show SpringReveal;
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/cover_art.dart';
import '../ui/component/desktop_context_menu.dart' show ContextMenuOrigin;
import '../ui/component/song_list_item.dart' show HorizontalSpringReveal, SpringColorBuilder;
import '../ui/component/spring_placement.dart';
import 'desktop_strings.dart';
import 'desktop_title_row.dart';

enum DesktopRailKind { album, artist, playlist }

/// One cover in the library rail: an album, artist or playlist the listener came back to.
@immutable
final class DesktopRailItem {
  const DesktopRailItem({
    required this.key,
    required this.kind,
    required this.title,
    required this.subtitle,
    required this.cover,
    required this.target,
  });

  /// The page's id: the page open in the stage and the album playing find their cover by it.
  final MediaId key;
  final DesktopRailKind kind;
  final String title;
  final String subtitle;
  final CoverRef? cover;

  /// What a click opens (Home's own targets).
  final HomeTarget target;
}

/// The rail's covers (Android desktopRailItems): the albums, artists and playlists the listener went
/// back to (Home's Activities, newest first), then the library's playlists not already among them,
/// [limit] at most.
List<DesktopRailItem> desktopRailItems(HomeContent content, {int limit = DesktopShellTokens.railLimit}) {
  final items = <DesktopRailItem>[];
  final seen = <MediaId>{};
  for (final entry in content.activityEntries) {
    final (MediaId id, DesktopRailKind kind)? keyed = switch (entry.target) {
      HomeOpenAlbum(:final album) when entry.entityType == ActivityEntityType.album => (
        album.id,
        DesktopRailKind.album,
      ),
      HomeOpenArtist(:final id) when entry.entityType == ActivityEntityType.artist => (id, DesktopRailKind.artist),
      HomeOpenPlaylist(:final playlist) when entry.entityType == ActivityEntityType.playlist => (
        playlist.id,
        DesktopRailKind.playlist,
      ),
      _ => null,
    };
    if (keyed == null || !seen.add(keyed.$1)) continue;
    items.add(
      DesktopRailItem(
        key: keyed.$1,
        kind: keyed.$2,
        title: entry.title,
        subtitle: entry.subtitle ?? '',
        cover: entry.cover,
        target: entry.target,
      ),
    );
  }
  for (final playlist in content.playlists) {
    if (!seen.add(playlist.id)) continue;
    items.add(
      DesktopRailItem(
        key: playlist.id,
        kind: DesktopRailKind.playlist,
        title: playlist.name,
        subtitle: playlist.owner ?? '',
        cover: playlist.coverArt,
        target: HomeOpenPlaylist(playlist),
      ),
    );
  }
  return items.take(limit).toList();
}

/// The Library panel's filters (the Mac's, Spotify's): all, playlists, albums, artists.
enum DesktopPanelFilter { all, playlists, albums, artists }

/// The open panel's rows (the Mac's panelItems): [items] once each, what was played lately first, narrowed by
/// [filter] and the panel's own [query] (title or artist; not the global search). Pure.
List<DesktopRailItem> desktopPanelItems(List<DesktopRailItem> items, DesktopPanelFilter filter, String query) {
  final seen = <MediaId>{};
  final typed = SearchQuery(query);
  return [
    for (final item in items)
      if (seen.add(item.key) &&
          switch (filter) {
            DesktopPanelFilter.all => true,
            DesktopPanelFilter.playlists => item.kind == DesktopRailKind.playlist,
            DesktopPanelFilter.albums => item.kind == DesktopRailKind.album,
            DesktopPanelFilter.artists => item.kind == DesktopRailKind.artist,
          } &&
          (typed.isBlank || typed.holds([item.title, item.subtitle])))
        item,
  ];
}

/// The library's own items for the open panel after the rail's shelf (the Mac's playlists, albums, artists).
List<DesktopRailItem> desktopLibraryPanelRest({
  List<Playlist>? playlists,
  List<Album>? albums,
  List<Artist>? artists,
}) => [
  for (final p in playlists ?? const <Playlist>[])
    DesktopRailItem(
      key: p.id,
      kind: DesktopRailKind.playlist,
      title: p.name,
      subtitle: p.owner ?? '',
      cover: p.coverArt,
      target: HomeOpenPlaylist(p),
    ),
  for (final a in albums ?? const <Album>[])
    DesktopRailItem(
      key: a.id,
      kind: DesktopRailKind.album,
      title: a.name,
      subtitle: a.artist ?? '',
      cover: a.coverArt,
      target: HomeOpenAlbum(a),
    ),
  for (final a in artists ?? const <Artist>[])
    DesktopRailItem(
      key: a.id,
      kind: DesktopRailKind.artist,
      title: a.name,
      subtitle: '',
      cover: a.coverArt,
      target: HomeOpenArtist(a.id, a.name),
    ),
];

/// The Library panel's rail (YOI-93, collapsed; prototype V1, Android DesktopRail): a column of covers —
/// recent albums, artists and playlists, newest first. A cover opens its page in the stage; hovering shows its
/// name; the page in the stage is marked at the rail's edge, and the album playing now wears a small dot. The
/// handle at its foot (or Ctrl+B) opens the panel.
class DesktopRail extends StatelessWidget {
  const DesktopRail({
    super.key,
    required this.items,
    required this.openKey,
    required this.playingKey,
    required this.onOpen,
    required this.onExpand,
    this.onMenu,
  });

  /// A cover's right click: its menu at the pointer (global).
  final void Function(DesktopRailItem item, Offset position)? onMenu;

  final List<DesktopRailItem> items;
  final MediaId? openKey;
  final MediaId? playingKey;
  final ValueChanged<DesktopRailItem> onOpen;
  final VoidCallback onExpand;

  @override
  Widget build(BuildContext context) {
    final strings = DesktopStrings.of(context);
    return Stack(
      key: const ValueKey('desktop-rail'),
      children: [
        // What was just opened or played springs to its place among the covers.
        SpringPlacement(
          orderKey: items.map((i) => i.key).join('\n'),
          child: ListView.builder(
            padding: const EdgeInsets.only(
              top: DesktopShellTokens.libraryHeadTop,
              bottom: DesktopShellTokens.railHandleRoom,
            ),
            itemCount: items.length,
            findChildIndexCallback: (key) => _indexOf(items, (key as ValueKey).value),
            itemBuilder: (context, i) {
              final item = items[i];
              return SpringPlaced(
                key: ValueKey(item.key),
                fadeIn: true,
                child: _RailCover(
                  item: item,
                  open: item.key == openKey,
                  playing: item.key == playingKey,
                  expanded: false,
                  onTap: () => onOpen(item),
                  onMenu: onMenu == null ? null : (at) => onMenu!(item, at),
                ),
              );
            },
          ),
        ),
        // The pull handle at the foot (the prototype's .rl-h): the panel opens.
        PositionedDirectional(
          start: 0,
          end: 0,
          bottom: DesktopShellTokens.railHandleBottom,
          child: Center(
            child: DesktopRoundKey(
              key: const ValueKey('desktop-rail-expand'),
              icon: YoinSymbols.chevronRight,
              label: strings.libraryExpand,
              shortcut: 'Ctrl B',
              quiet: true,
              size: DesktopShellTokens.railHandle,
              iconSize: DesktopShellTokens.railHandleIcon,
              onTap: onExpand,
            ),
          ),
        ),
      ],
    );
  }
}

/// The open Library panel (YOI-93, the Mac's LibraryPanel, Spotify's "Your Library"): its title and three
/// keys — Search (a field that filters the panel only; not the title row's search), Full screen (the Library
/// fills the content area) and Collapse (back to the rail, Ctrl+B) — the filter chips, then the library as
/// rows (cover, name, artist; from [DesktopShellTokens.libraryKindMinWidth] what each is at the row's end).
class DesktopLibraryPanel extends StatefulWidget {
  const DesktopLibraryPanel({
    super.key,
    required this.items,
    required this.openKey,
    required this.playingKey,
    required this.onOpen,
    required this.onFullScreen,
    required this.onCollapse,
    this.loaded = true,
    this.onMenu,
  });

  /// The whole library, what was played lately first (repeats are dropped).
  final List<DesktopRailItem> items;
  final MediaId? openKey;
  final MediaId? playingKey;
  final ValueChanged<DesktopRailItem> onOpen;
  final void Function(DesktopRailItem item, Offset position)? onMenu;
  final VoidCallback onFullScreen;
  final VoidCallback onCollapse;

  /// The library has been read (an empty list then says so).
  final bool loaded;

  @override
  State<DesktopLibraryPanel> createState() => _DesktopLibraryPanelState();
}

class _DesktopLibraryPanelState extends State<DesktopLibraryPanel> {
  DesktopPanelFilter _filter = DesktopPanelFilter.all;
  bool _searching = false;
  final TextEditingController _query = TextEditingController();
  final FocusNode _field = FocusNode(debugLabel: 'library panel search');

  @override
  void initState() {
    super.initState();
    _query.addListener(() => setState(() {}));
  }

  @override
  void dispose() {
    _query.dispose();
    _field.dispose();
    super.dispose();
  }

  void _toggleSearch() {
    setState(() => _searching = !_searching);
    if (_searching) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted && _searching) _field.requestFocus();
      });
    } else {
      _query.clear();
      // The field is still there while it folds away.
      _field.unfocus();
    }
  }

  void _closeSearch() {
    _query.clear();
    _field.unfocus();
    setState(() => _searching = false);
  }

  @override
  Widget build(BuildContext context) {
    final strings = DesktopStrings.of(context);
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final rows = desktopPanelItems(widget.items, _filter, _query.text);
    return Column(
      key: const ValueKey('desktop-library-panel'),
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsetsDirectional.only(
            start: DesktopShellTokens.libraryHeadStart,
            end: DesktopShellTokens.libraryHeadEnd,
            top: DesktopShellTokens.libraryHeadTop,
          ),
          child: Row(
            children: [
              Expanded(
                child: Text(
                  strings.libraryTitle,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: theme.textTheme.titleMedium!.copyWith(color: colors.onSurface, fontWeight: FontWeight.w600),
                ),
              ),
              DesktopRoundKey(
                key: const ValueKey('desktop-library-search'),
                icon: YoinSymbols.search,
                label: strings.librarySearch,
                selected: _searching,
                size: DesktopShellTokens.libraryKey,
                iconSize: DesktopShellTokens.libraryKeyIcon,
                onTap: _toggleSearch,
              ),
              DesktopRoundKey(
                key: const ValueKey('desktop-library-full-screen'),
                icon: YoinSymbols.openInFull,
                label: strings.libraryFullScreen,
                shortcut: 'Ctrl 2',
                size: DesktopShellTokens.libraryKey,
                iconSize: DesktopShellTokens.railHandleIcon,
                onTap: widget.onFullScreen,
              ),
              DesktopRoundKey(
                key: const ValueKey('desktop-library-collapse'),
                icon: YoinSymbols.chevronLeft,
                label: strings.libraryCollapse,
                shortcut: 'Ctrl B',
                size: DesktopShellTokens.libraryKey,
                iconSize: DesktopShellTokens.libraryKeyIcon,
                onTap: widget.onCollapse,
              ),
            ],
          ),
        ),
        // The field unfolds under the header, the chips and rows moving down with it.
        IgnorePointer(
          ignoring: !_searching,
          child: SpringReveal(
            visible: _searching,
            child: Padding(
              padding: const EdgeInsetsDirectional.only(
                start: DesktopShellTokens.librarySearchInset,
                end: DesktopShellTokens.librarySearchInset,
                top: DesktopShellTokens.gap,
              ),
              child: _PanelSearchField(
                controller: _query,
                focusNode: _field,
                hint: strings.librarySearch,
                onEscape: _closeSearch,
              ),
            ),
          ),
        ),
        SingleChildScrollView(
          scrollDirection: Axis.horizontal,
          padding: const EdgeInsetsDirectional.only(
            start: DesktopShellTokens.librarySearchInset,
            end: DesktopShellTokens.librarySearchInset,
            top: DesktopShellTokens.libraryChipsTop,
            bottom: DesktopShellTokens.libraryChipsBottom,
          ),
          child: Row(
            children: [
              for (final (i, (filter, label)) in [
                (DesktopPanelFilter.all, strings.filterAll),
                (DesktopPanelFilter.playlists, strings.filterPlaylists),
                (DesktopPanelFilter.albums, strings.filterAlbums),
                (DesktopPanelFilter.artists, strings.filterArtists),
              ].indexed) ...[
                if (i > 0) const SizedBox(width: DesktopShellTokens.libraryChipGap),
                _PanelChip(
                  key: ValueKey(('desktop-library-chip', filter)),
                  label: label,
                  selected: _filter == filter,
                  onTap: () => setState(() => _filter = filter),
                ),
              ],
            ],
          ),
        ),
        Expanded(
          child: rows.isEmpty && (widget.loaded || _query.text.trim().isNotEmpty)
              ? Padding(
                  padding: const EdgeInsets.all(DesktopShellTokens.libraryEmptyPadding),
                  child: Text(
                    _query.text.trim().isEmpty ? strings.libraryEmpty : strings.libraryNoMatch,
                    style: theme.textTheme.bodyMedium!.copyWith(color: colors.onSurfaceVariant),
                  ),
                )
              : LayoutBuilder(
                  builder: (context, constraints) {
                    final wide = constraints.maxWidth >= DesktopShellTokens.libraryKindMinWidth;
                    return SpringPlacement(
                      orderKey: rows.map((i) => i.key).join('\n'),
                      child: ListView.builder(
                        padding: const EdgeInsets.only(
                          top: DesktopShellTokens.libraryChipsBottom,
                          bottom: DesktopShellTokens.railBottomPadding,
                        ),
                        itemCount: rows.length,
                        findChildIndexCallback: (key) => _indexOf(rows, (key as ValueKey).value),
                        itemBuilder: (context, i) {
                          final item = rows[i];
                          return SpringPlaced(
                            key: ValueKey(item.key),
                            fadeIn: true,
                            child: _RailCover(
                              key: ValueKey(('desktop-library-row', item.key)),
                              item: item,
                              open: item.key == widget.openKey,
                              playing: item.key == widget.playingKey,
                              expanded: true,
                              kind: wide ? _kindLabel(strings, item.kind) : null,
                              onTap: () => widget.onOpen(item),
                              onMenu: widget.onMenu == null ? null : (at) => widget.onMenu!(item, at),
                            ),
                          );
                        },
                      ),
                    );
                  },
                ),
        ),
      ],
    );
  }
}

/// A row's place now, so it keeps its state when the order changes.
int? _indexOf(List<DesktopRailItem> items, Object? key) {
  final i = items.indexWhere((item) => item.key == key);
  return i < 0 ? null : i;
}

String _kindLabel(DesktopStrings strings, DesktopRailKind kind) => switch (kind) {
  DesktopRailKind.album => strings.kindAlbum,
  DesktopRailKind.playlist => strings.kindPlaylist,
  DesktopRailKind.artist => strings.kindArtist,
};

/// The panel's search field: a pill under the head; Esc clears it and puts it away.
class _PanelSearchField extends StatelessWidget {
  const _PanelSearchField({
    required this.controller,
    required this.focusNode,
    required this.hint,
    required this.onEscape,
  });

  final TextEditingController controller;
  final FocusNode focusNode;
  final String hint;
  final VoidCallback onEscape;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return CallbackShortcuts(
      bindings: {const SingleActivator(LogicalKeyboardKey.escape): onEscape},
      child: Container(
        height: DesktopShellTokens.librarySearchHeight,
        padding: const EdgeInsets.symmetric(horizontal: DesktopShellTokens.librarySearchInset),
        decoration: ShapeDecoration(color: colors.surfaceContainerHigh, shape: const StadiumBorder()),
        child: Row(
          children: [
            Icon(YoinSymbols.search, size: DesktopShellTokens.librarySearchIcon, color: colors.onSurfaceVariant),
            const SizedBox(width: DesktopShellTokens.librarySearchIconGap),
            Expanded(
              child: TextField(
                key: const ValueKey('desktop-library-search-field'),
                controller: controller,
                focusNode: focusNode,
                maxLines: 1,
                style: theme.textTheme.bodyMedium!.copyWith(color: colors.onSurface),
                decoration: InputDecoration.collapsed(
                  hintText: hint,
                  hintStyle: theme.textTheme.bodyMedium!.copyWith(color: colors.onSurfaceVariant),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// One filter chip (the Mac's Chip): outlined, the secondary container and a check while selected.
class _PanelChip extends StatelessWidget {
  const _PanelChip({super.key, required this.label, required this.selected, required this.onTap});

  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final reduce = MediaQuery.maybeDisableAnimationsOf(context) ?? false;
    final check = Padding(
      padding: const EdgeInsetsDirectional.only(end: DesktopShellTokens.libraryChipCheckGap),
      child: Icon(YoinSymbols.check, size: DesktopShellTokens.libraryChipCheck, color: colors.onSecondaryContainer),
    );
    // Without the check, the rest of the wider start padding.
    const plain = SizedBox(width: DesktopShellTokens.libraryChipPadding - DesktopShellTokens.libraryChipCheckPadding);
    return Semantics(
      selected: selected,
      button: true,
      child: SpringColorBuilder(
        color: selected ? colors.secondaryContainer : colors.secondaryContainer.withValues(alpha: 0),
        builder: (fill) => Material(
          color: fill,
          shape: StadiumBorder(side: BorderSide(color: Color.lerp(colors.outlineVariant, fill, fill.a)!)),
          clipBehavior: Clip.antiAlias,
          child: InkWell(
            onTap: onTap,
            child: Container(
              height: DesktopShellTokens.libraryChipHeight,
              padding: const EdgeInsetsDirectional.only(
                start: DesktopShellTokens.libraryChipCheckPadding,
                end: DesktopShellTokens.libraryChipPadding,
              ),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  if (reduce) ...[if (selected) check else plain] else ...[
                    HorizontalSpringReveal(visible: !selected, child: plain),
                    HorizontalSpringReveal(visible: selected, child: check),
                  ],
                  Text(
                    label,
                    style: theme.textTheme.labelLarge!.copyWith(
                      color: Color.lerp(colors.onSurfaceVariant, colors.onSecondaryContainer, fill.a),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _RailCover extends StatefulWidget {
  const _RailCover({
    super.key,
    required this.item,
    required this.open,
    required this.playing,
    required this.expanded,
    required this.onTap,
    this.onMenu,
    this.kind,
  });

  final DesktopRailItem item;
  final bool open;
  final bool playing;
  final bool expanded;
  final VoidCallback onTap;
  final ValueChanged<Offset>? onMenu;

  /// A wide panel's row: what the item is, at the row's end.
  final String? kind;

  @override
  State<_RailCover> createState() => _RailCoverState();
}

class _RailCoverState extends State<_RailCover> with TickerProviderStateMixin {
  late final SpringValue _lift = SpringValue(vsync: this, initial: 1, spring: YoinSprings.defaultSpatial);
  late final SpringValue _mark = SpringValue(
    vsync: this,
    initial: widget.open ? 1 : 0,
    spring: YoinSprings.standardDefaultSpatial,
  );

  @override
  void didUpdateWidget(_RailCover oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.open != widget.open) _drive(_mark, widget.open ? 1 : 0);
  }

  void _drive(SpringValue v, double target) =>
      MediaQuery.disableAnimationsOf(context) ? v.snapTo(target) : v.animateTo(target);

  /// A row's second line (the Mac's): an album's artist; a playlist or an artist says what it is.
  String? _subtitle(BuildContext context) => switch (widget.item.kind) {
    DesktopRailKind.album => widget.item.subtitle,
    final kind => _kindLabel(DesktopStrings.of(context), kind),
  };

  @override
  void dispose() {
    _lift.dispose();
    _mark.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final item = widget.item;
    final artist = item.kind == DesktopRailKind.artist;
    final cover = SizedBox.square(
      dimension: DesktopShellTokens.railCover,
      child: Stack(
        clipBehavior: Clip.none,
        children: [
          ClipRRect(
            borderRadius: BorderRadius.circular(
              artist ? DesktopShellTokens.railCover / 2 : DesktopShellTokens.railCoverRadius,
            ),
            child: item.cover == null && item.kind != DesktopRailKind.playlist
                ? ColoredBox(
                    color: colors.surfaceContainerHighest,
                    child: Center(
                      child: Icon(switch (item.kind) {
                        DesktopRailKind.album => YoinSymbols.album,
                        DesktopRailKind.artist => YoinSymbols.artist,
                        DesktopRailKind.playlist => YoinSymbols.playlist,
                      }, color: colors.onSurfaceVariant),
                    ),
                  )
                : CoverArt(
                    cover: item.cover,
                    size: DesktopShellTokens.railCover,
                    radius: 0,
                    requestSize: DesktopShellTokens.railCoverRequest,
                    letterName: item.kind == DesktopRailKind.playlist ? item.title : null,
                  ),
          ),
          if (widget.playing)
            PositionedDirectional(
              top: -DesktopShellTokens.railDotOffset,
              end: -DesktopShellTokens.railDotOffset,
              child: Container(
                width: DesktopShellTokens.railDot,
                height: DesktopShellTokens.railDot,
                padding: const EdgeInsets.all(DesktopShellTokens.railDotRing),
                decoration: BoxDecoration(color: colors.surfaceContainerLow, shape: BoxShape.circle),
                child: DecoratedBox(
                  decoration: BoxDecoration(color: colors.primary, shape: BoxShape.circle),
                ),
              ),
            ),
        ],
      ),
    );
    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => _drive(_lift, DesktopShellTokens.railHoverLift),
      onExit: (_) => _drive(_lift, 1),
      child: Semantics(
        button: true,
        selected: widget.open,
        label: item.subtitle.isEmpty ? item.title : '${item.title}, ${item.subtitle}',
        excludeSemantics: true,
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: widget.onTap,
          onSecondaryTapUp: widget.onMenu == null
              ? null
              : (details) => widget.onMenu!(ContextMenuOrigin.take() ?? details.globalPosition),
          child: SizedBox(
            height: widget.expanded ? DesktopShellTokens.railRowExpanded : DesktopShellTokens.railRow,
            child: Stack(
              children: [
                // The page in the stage: a short bar on the rail's start edge.
                PositionedDirectional(
                  start: DesktopShellTokens.railMarkInset,
                  top: 0,
                  bottom: 0,
                  child: Center(
                    child: AnimatedBuilder(
                      animation: _mark.animation,
                      builder: (context, _) {
                        final m = _mark.value.clamp(0.0, 1.0);
                        return Opacity(
                          opacity: m,
                          child: Transform.scale(
                            scaleY: m,
                            child: Container(
                              width: DesktopShellTokens.railMarkWidth,
                              height: DesktopShellTokens.railCover * 0.6,
                              decoration: BoxDecoration(
                                color: colors.primary,
                                borderRadius: BorderRadius.circular(DesktopShellTokens.railMarkWidth / 2),
                              ),
                            ),
                          ),
                        );
                      },
                    ),
                  ),
                ),
                Padding(
                  padding: const EdgeInsetsDirectional.only(
                    start: DesktopShellTokens.railCoverInset,
                    end: DesktopShellTokens.railKeyEnd,
                  ),
                  child: Row(
                    children: [
                      // Beside the cover, never over its neighbour; an open rail has the name written already.
                      TooltipVisibility(
                        visible: !widget.expanded,
                        child: Tooltip(
                          message: item.title,
                          positionDelegate: _besideCover,
                          child: AnimatedBuilder(
                            animation: _lift.animation,
                            builder: (context, child) => Transform.scale(scale: _lift.value, child: child),
                            child: cover,
                          ),
                        ),
                      ),
                      if (widget.expanded) ...[
                        const SizedBox(width: DesktopShellTokens.railNameGap),
                        Expanded(
                          child: Column(
                            mainAxisSize: MainAxisSize.min,
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                item.title,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: theme.textTheme.titleSmall!.copyWith(color: colors.onSurface),
                              ),
                              if (_subtitle(context) case final sub? when sub.isNotEmpty)
                                Text(
                                  sub,
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: theme.textTheme.bodySmall!.copyWith(color: colors.onSurfaceVariant),
                                ),
                            ],
                          ),
                        ),
                      ],
                      if (widget.kind case final kind?)
                        Padding(
                          padding: const EdgeInsetsDirectional.only(start: DesktopShellTokens.libraryKindGap),
                          child: Text(
                            kind,
                            style: theme.textTheme.labelMedium!.copyWith(color: colors.onSurfaceVariant),
                          ),
                        ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// A cover's name to the right of it, at its middle (to the left where the right has no room).
Offset _besideCover(TooltipPositionContext context) {
  const gap = 8.0;
  final reach = context.targetSize.width / 2 + gap;
  final right = context.target.dx + reach;
  final fits = right + context.tooltipSize.width <= context.overlaySize.width;
  final x = fits ? right : context.target.dx - reach - context.tooltipSize.width;
  final y = context.target.dy - context.tooltipSize.height / 2;
  final lowest = context.overlaySize.height - context.tooltipSize.height;
  return Offset(x < 0 ? 0 : x, y.clamp(0.0, lowest < 0 ? 0.0 : lowest));
}
