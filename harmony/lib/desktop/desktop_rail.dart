import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/activity/activity.dart';
import '../data/model/model.dart';
import '../home/home_ui_state.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/cover_art.dart';
import '../ui/component/desktop_context_menu.dart' show ContextMenuOrigin;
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

/// The library rail (prototype V1, Android DesktopRail): a column of covers — recent albums, artists
/// and playlists, newest first. A cover opens its page in the stage; hovering shows its name; the page
/// in the stage is marked at the rail's edge, and the album playing now wears a small dot. The key at
/// the top (or Ctrl+B) opens it into a list with names.
class DesktopRail extends StatelessWidget {
  const DesktopRail({
    super.key,
    required this.items,
    required this.openKey,
    required this.playingKey,
    required this.onOpen,
    required this.expanded,
    required this.onToggleExpanded,
    this.onMenu,
  });

  /// A cover's right click: its menu at the pointer (global).
  final void Function(DesktopRailItem item, Offset position)? onMenu;

  final List<DesktopRailItem> items;
  final MediaId? openKey;
  final MediaId? playingKey;
  final ValueChanged<DesktopRailItem> onOpen;
  final bool expanded;
  final VoidCallback onToggleExpanded;

  @override
  Widget build(BuildContext context) {
    final strings = DesktopStrings.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsetsDirectional.only(
            top: DesktopShellTokens.gap,
            start: DesktopShellTokens.railCoverInset,
            end: DesktopShellTokens.railKeyEnd,
          ),
          child: Align(
            alignment: expanded ? AlignmentDirectional.centerEnd : AlignmentDirectional.centerStart,
            child: DesktopRoundKey(
              icon: expanded ? YoinSymbols.chevronLeft : YoinSymbols.library,
              label: strings.library,
              shortcut: 'Ctrl B',
              quiet: true,
              onTap: onToggleExpanded,
            ),
          ),
        ),
        Expanded(
          child: ListView.builder(
            padding: const EdgeInsets.only(top: DesktopShellTokens.gap, bottom: DesktopShellTokens.railBottomPadding),
            itemCount: items.length,
            itemBuilder: (context, i) {
              final item = items[i];
              return _RailCover(
                key: ValueKey(item.key),
                item: item,
                open: item.key == openKey,
                playing: item.key == playingKey,
                expanded: expanded,
                onTap: () => onOpen(item),
                onMenu: onMenu == null ? null : (at) => onMenu!(item, at),
              );
            },
          ),
        ),
      ],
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
  });

  final DesktopRailItem item;
  final bool open;
  final bool playing;
  final bool expanded;
  final VoidCallback onTap;
  final ValueChanged<Offset>? onMenu;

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
            child: item.cover == null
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
                  // As a list the row is laid out at the list's width and clipped while the rail widens.
                  child: _AtListWidth(
                    active: widget.expanded,
                    child: Row(
                      children: [
                        Tooltip(
                          message: item.title,
                          preferBelow: false,
                          child: AnimatedBuilder(
                            animation: _lift.animation,
                            builder: (context, child) => Transform.scale(scale: _lift.value, child: child),
                            child: cover,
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
                                if (item.subtitle.isNotEmpty)
                                  Text(
                                    item.subtitle,
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: theme.textTheme.bodySmall!.copyWith(color: colors.onSurfaceVariant),
                                  ),
                              ],
                            ),
                          ),
                        ],
                      ],
                    ),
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

/// While [active], lays [child] out at the open list's width and clips it to the room it has.
class _AtListWidth extends StatelessWidget {
  const _AtListWidth({required this.active, required this.child});

  final bool active;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    if (!active) return child;
    const width =
        DesktopShellTokens.railExpandedWidth - DesktopShellTokens.railCoverInset - DesktopShellTokens.railKeyEnd;
    return ClipRect(
      child: OverflowBox(alignment: AlignmentDirectional.centerStart, minWidth: width, maxWidth: width, child: child),
    );
  }
}
