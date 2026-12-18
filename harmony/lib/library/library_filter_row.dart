import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/expressive_segment_chip.dart';
import '../ui/component/song_list_item.dart';
import 'library_tab_chip.dart';
import 'library_sort.dart';
import 'library_strings.dart';

/// The Inbox's chip in Library's row (Android LibraryInboxChip; docs/design.md
/// › Inbox): on or off, and whether the free Inbox is full (the red mark by
/// its label, which opens the capacity page).
@immutable
class LibraryInboxChip {
  const LibraryInboxChip({
    required this.label,
    required this.selected,
    required this.full,
    required this.fullLabel,
    required this.onSelectedChange,
    required this.onFullTap,
    this.parts,
  });

  final String label;
  final bool selected;
  final bool full;

  /// The red mark's spoken name ("Inbox is full").
  final String fullLabel;
  final ValueChanged<bool> onSelectedChange;
  final VoidCallback onFullTap;

  /// The Inbox's kinds, while it holds two or more (YOI-92).
  final LibraryTabParts? parts;
}

/// The chip just turned on is scrolled at least this clear of both ends.
const chipRevealMargin = 24.0;

String libraryTabLabel(LibraryStrings s, LibraryTab tab) => switch (tab) {
  LibraryTab.all => s.searchFilterAll,
  LibraryTab.playlists => s.tabPlaylists,
  LibraryTab.artists => s.tabArtists,
  LibraryTab.albums => s.tabAlbums,
  LibraryTab.songs => s.tabSongs,
  LibraryTab.favorites => s.tabFavorites,
};

/// The view switch (LibraryFilterRow): chips in order; with one on, an ✕
/// unfolds in front of the row and the chips' start padding springs 16 → 8.
/// The chip just turned on scrolls into view (spring), alongside the unfold
/// and once more when it lands; then the row belongs to the user.
///
/// Both of Library's levels sit in this one row (YOI-92): the chip on that has
/// sub-views of its own ([parts]: Playlists' All | By You, Albums' kinds,
/// Favorites' groups; the Inbox's kinds on its chip) grows into a split pill
/// holding them ([LibraryTabChip]). A pill wider than the row lands with its
/// start in view and the row, not the pill, scrolls on. The ✕ puts the view's
/// part back to All too.
class LibraryFilterRow extends StatefulWidget {
  const LibraryFilterRow({
    super.key,
    required this.tabs,
    required this.selected,
    required this.onSelect,
    this.parts,
    this.inbox,
  });

  final List<LibraryTab> tabs;
  final LibraryTab selected;

  /// Called with the tapped chip (the view model turns a second tap into All).
  final ValueChanged<LibraryTab> onSelect;

  /// A view's own sub-views, offered while it is on (null: a plain chip).
  final LibraryTabParts? Function(LibraryTab tab)? parts;

  /// The Inbox's chip, first in the row; null where there is none.
  final LibraryInboxChip? inbox;

  @override
  State<LibraryFilterRow> createState() => _LibraryFilterRowState();
}

class _LibraryFilterRowState extends State<LibraryFilterRow> with TickerProviderStateMixin {
  final _scroll = ScrollController();
  final _keys = <LibraryTab, GlobalKey>{};
  final _inboxKey = GlobalKey(debugLabel: 'inbox');
  final _viewportKey = GlobalKey(debugLabel: 'chips viewport');
  late final SpringValue _start = SpringValue(
    vsync: this,
    initial: _filtered(widget) ? 8 : 16,
    spring: YoinSprings.standardDefaultSpatial,
  );
  late final SpringValue _reveal = SpringValue(vsync: this, initial: 0, spring: YoinSprings.standardDefaultSpatial);
  int _revealFrames = 0;

  @override
  void initState() {
    super.initState();
    _reveal.animation.addListener(_applyReveal);
  }

  /// A view or the Inbox is on: the ✕ shows.
  bool _filtered(LibraryFilterRow w) => w.selected != LibraryTab.all || w.inbox?.selected == true;

  @override
  void didUpdateWidget(LibraryFilterRow old) {
    super.didUpdateWidget(old);
    if (old.selected != widget.selected || old.inbox?.selected != widget.inbox?.selected) {
      _start.animateTo(_filtered(widget) ? 8 : 16);
      if (_filtered(widget)) {
        // Follow the chip while the ✕ unfolds (about 30 frames), then once more.
        _revealFrames = 30;
        WidgetsBinding.instance.addPostFrameCallback((_) => _revealSelected());
      }
    }
  }

  @override
  void dispose() {
    _scroll.dispose();
    _start.dispose();
    _reveal.dispose();
    super.dispose();
  }

  void _revealSelected() {
    if (!mounted || !_scroll.hasClients) return;
    final chip = (widget.inbox?.selected == true ? _inboxKey : _keys[widget.selected])?.currentContext?.findRenderObject()
        as RenderBox?;
    // Measured in the chips' own viewport (after the ✕), the part of the row that scrolls.
    final row = _viewportKey.currentContext?.findRenderObject() as RenderBox?;
    if (chip == null || row == null || !chip.attached || !row.attached) return;
    final left = chip.localToGlobal(Offset.zero, ancestor: row).dx;
    final right = left + chip.size.width;
    final width = row.size.width;
    final p = _scroll.position;
    var target = p.pixels;
    if (left < chipRevealMargin || right - left > width - 2 * chipRevealMargin) {
      // A split pill wider than the row lands with its start in view.
      target += left - chipRevealMargin;
    } else if (right > width - chipRevealMargin) {
      target += right - (width - chipRevealMargin);
    }
    target = target.clamp(p.minScrollExtent, p.maxScrollExtent);
    if ((target - p.pixels).abs() > 0.5) {
      if ((_reveal.value - p.pixels).abs() > 1) _reveal.snapTo(p.pixels);
      _reveal.animateTo(target);
    }
    if (_revealFrames-- > 0) WidgetsBinding.instance.addPostFrameCallback((_) => _revealSelected());
  }

  void _applyReveal() {
    if (_scroll.hasClients && (_scroll.offset - _reveal.value).abs() > 0.1) _scroll.jumpTo(_reveal.value);
  }

  @override
  Widget build(BuildContext context) {
    final strings = LibraryStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final on = _filtered(widget);
    final inbox = widget.inbox;
    final inboxOn = inbox?.selected == true;
    return Semantics(
      container: true,
      child: Row(
        children: [
          HorizontalSpringReveal(
            visible: on,
            child: Padding(
              padding: const EdgeInsetsDirectional.only(start: 16),
              child: IconButton.filledTonal(
                tooltip: strings.cdClearFilter,
                style: IconButton.styleFrom(
                  backgroundColor: colors.surfaceContainerHigh,
                  foregroundColor: colors.onSurfaceVariant,
                  fixedSize: const Size.square(LibraryTokens.chipHeight),
                  minimumSize: const Size.square(LibraryTokens.chipHeight),
                ),
                icon: const Icon(YoinSymbols.close, size: LibraryTokens.clearIcon),
                onPressed: () {
                  // The view's own part goes back to All too.
                  if (inboxOn) {
                    inbox!.parts?.onSelect(0);
                    inbox.onSelectedChange(false);
                  } else {
                    widget.parts?.call(widget.selected)?.onSelect(0);
                    widget.onSelect(widget.selected);
                  }
                },
              ),
            ),
          ),
          Expanded(
            child: NotificationListener<ScrollStartNotification>(
              onNotification: (n) {
                // A user drag takes the row back.
                if (n.dragDetails != null) {
                  _revealFrames = 0;
                  _reveal.snapTo(_scroll.offset);
                }
                return false;
              },
              child: HorizontalEdgeFade(
                key: _viewportKey,
                controller: _scroll,
                child: AnimatedBuilder(
                  animation: _start.animation,
                  builder: (context, _) => SingleChildScrollView(
                    controller: _scroll,
                    scrollDirection: Axis.horizontal,
                    padding: EdgeInsetsDirectional.only(start: _start.value, end: 16),
                    child: Row(
                      children: [
                        // The Inbox first: the one view with something to do.
                        if (inbox != null) ...[
                          _InboxChip(
                            key: _inboxKey,
                            chip: inbox,
                            onTap: () {
                              if (!inboxOn && widget.selected != LibraryTab.all) widget.onSelect(widget.selected);
                              inbox.onSelectedChange(!inboxOn);
                            },
                          ),
                          if (widget.tabs.isNotEmpty) const SizedBox(width: LibraryTokens.chipGap),
                        ],
                        for (final (i, tab) in widget.tabs.indexed) ...[
                          if (i > 0) const SizedBox(width: LibraryTokens.chipGap),
                          LibraryTabChip(
                            key: _keys.putIfAbsent(tab, GlobalKey.new),
                            label: libraryTabLabel(strings, tab),
                            // With the Inbox on none of the views reads on.
                            selected: widget.selected == tab && !inboxOn,
                            parts: widget.selected == tab && !inboxOn ? widget.parts?.call(tab) : null,
                            onTap: () {
                              if (inboxOn) {
                                inbox!.onSelectedChange(false);
                                if (widget.selected != tab) widget.onSelect(tab);
                                return;
                              }
                              widget.onSelect(tab);
                            },
                          ),
                        ],
                      ],
                    ),
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// The Inbox chip ([LibraryTabChip], its kinds' split pill while on), with the red mark by its label while the
/// free Inbox is full.
class _InboxChip extends StatelessWidget {
  const _InboxChip({super.key, required this.chip, required this.onTap});

  final LibraryInboxChip chip;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return LibraryTabChip(
      label: chip.label,
      selected: chip.selected,
      onTap: onTap,
      parts: chip.selected ? chip.parts : null,
      trailing: !chip.full
          ? null
          : Semantics(
              button: true,
              label: chip.fullLabel,
              excludeSemantics: true,
              child: GestureDetector(
                onTap: chip.onFullTap,
                child: Container(
                  width: 20,
                  height: 20,
                  alignment: Alignment.center,
                  decoration: BoxDecoration(color: colors.error, shape: BoxShape.circle),
                  child: Text('!', style: TextStyle(color: colors.onError, fontWeight: FontWeight.w700, fontSize: 13)),
                ),
              ),
            ),
    );
  }
}
