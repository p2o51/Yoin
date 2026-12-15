import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../data/playlist/playlist_picker.dart';
import '../../library/playlist_picker_session.dart';
import '../../nowplaying/haptics.dart';
import '../../shell/bar_suppression.dart';
import '../../theme/motion.dart';
import '../../theme/tokens.dart';
import '../adaptive/yoin_window_info.dart';
import '../shapes/shape_path.dart';
import 'component_strings.dart';
import 'cover_art.dart';
import 'expressive_text_field.dart';
import 'meta_line.dart';
import 'yoin_dialog.dart';
import 'yoin_dropdown_menu.dart';
import 'yoin_loading_indicator.dart';

/// Add to playlist as Spotify's "Saved in" sheet (YOI-49; Android
/// PlaylistPickerSheet.kt, the Mac's popover is the same staged model). The
/// title row ("Saved in" for one song, "Add to playlist" for several, a small
/// loading indicator beside it while Saved in is still being read, New
/// playlist at the end); Favorites (the heart) and the playlists that already
/// hold the song, checked; Find a playlist and Sort; then every playlist the
/// user can add to, each a toggle. Several at once. There is no Cancel / Done
/// (owner 2026-12-07): leaving the sheet — a swipe down, the scrim, back, or
/// the handle — writes what was staged ([PlaylistPickerSession.commit]), and
/// the summary's Undo is the way back. Nothing staged: it just closes.
///
/// Medium and wider windows get the sheet in a 560 dp column (a dialog's
/// width), not a list stretched across a tablet. The desktop shell opens the
/// same sheet (it has no popover of its own).
Future<void> showAddToPlaylistSheet(BuildContext context, {required PlaylistPickerSession session}) async {
  final wide = YoinWindowInfo.of(context).width >= YoinWindowInfo.mediumWidth;
  unawaited(session.load());
  await showModalBottomSheet<void>(
    context: context,
    useSafeArea: true,
    isScrollControlled: true,
    showDragHandle: false,
    constraints: wide ? const BoxConstraints(maxWidth: SheetTokens.playlistSheetMaxWidth) : null,
    backgroundColor: Theme.of(context).colorScheme.surfaceContainer,
    // The window's bar sits above the Navigator: a sheet sends it away.
    builder: (_) => ChromeBarSuppression(child: AddToPlaylistSheet(session: session)),
  );
  // A swipe, the scrim, back or the handle: the staged changes are written (dismiss = Done).
  unawaited(session.commit());
}

class AddToPlaylistSheet extends StatefulWidget {
  const AddToPlaylistSheet({super.key, required this.session});

  final PlaylistPickerSession session;

  @override
  State<AddToPlaylistSheet> createState() => _AddToPlaylistSheetState();
}

class _AddToPlaylistSheetState extends State<AddToPlaylistSheet> {
  PlaylistPickerSession get _session => widget.session;
  late final _find = TextEditingController(text: _session.query);
  bool _leaving = false;

  @override
  void initState() {
    super.initState();
    _session.addListener(_changed);
    _find.addListener(() => _session.setQuery(_find.text));
  }

  @override
  void dispose() {
    _session.removeListener(_changed);
    _find.dispose();
    super.dispose();
  }

  void _changed() {
    if (!mounted) return;
    // Staging a new playlist clears the query: the field follows.
    if (_find.text != _session.query) _find.text = _session.query;
    setState(() {});
  }

  /// The handle ("Close and save"): slides away, then writes, as a swipe does.
  void _leave() {
    if (_leaving) return;
    _leaving = true;
    YoinHaptics.confirm();
    Navigator.of(context).pop();
  }

  Future<void> _newPlaylist() async {
    YoinHaptics.tick();
    final strings = ComponentStrings.of(context);
    final name = await showPlaylistNameDialog(
      context,
      title: strings.playlistNewTitle,
      label: strings.playlistNameLabel,
      confirmLabel: strings.playlistCreate,
      cancelLabel: strings.playlistCancel,
      initial: _session.query.trim(),
    );
    if (name == null || !mounted) return;
    YoinHaptics.confirm();
    _session.stageNewPlaylist(name);
  }

  @override
  Widget build(BuildContext context) {
    final media = MediaQuery.of(context);
    // Full height on a phone (Android skipPartiallyExpanded); the keyboard lifts the list.
    final height = media.size.height - media.padding.top;
    return Padding(
      padding: EdgeInsets.only(bottom: media.viewInsets.bottom),
      child: SizedBox(
        height: (height - media.viewInsets.bottom).clamp(0, double.infinity),
        child: Column(
          children: [
            _SaveHandle(onTap: _leave),
            _TitleRow(session: _session, onNewPlaylist: _newPlaylist),
            Expanded(
              child: ListView(
                padding: EdgeInsets.only(bottom: 24 + (media.viewInsets.bottom > 0 ? 0 : media.padding.bottom)),
                children: _items(context),
              ),
            ),
          ],
        ),
      ),
    );
  }

  List<Widget> _items(BuildContext context) {
    final strings = ComponentStrings.of(context);
    final s = _session;
    final query = s.query.trim();
    final sections = s.sections;
    final creates = s.creates;
    final others = s.single ? sections.others : [...sections.savedIn, ...sections.others];
    final message = switch (s.list) {
      PlaylistPickerListState.loading => strings.playlistLoading,
      PlaylistPickerListState.failed => strings.playlistLoadFailed,
      _ when s.rows.isEmpty && creates.isEmpty => strings.playlistNone,
      _ when query.isNotEmpty && others.isEmpty && creates.isEmpty => strings.playlistNoMatch(query),
      _ => null,
    };
    Widget playlistRow(String key) {
      final row = s.rows[key]!;
      final updated = s.updatedLabel(row.updatedAtMs);
      return _ToggleRow(
        key: ValueKey('picker-$key'),
        title: row.name,
        meta: [
          if (row.songCount case final n?) MetaPlain(strings.playlistSongCount(n)),
          if (updated != null) MetaMuted(updated),
        ],
        on: s.picks.isOn(key),
        pending: s.picks.isPending(key),
        enabled: s.canToggle(key),
        onToggle: () {
          YoinHaptics.tick();
          s.toggle(key);
        },
        leading: _PlaylistCover(row: row),
      );
    }

    return [
      for (final name in creates)
        _ToggleRow(
          key: ValueKey('picker-new:$name'),
          title: name,
          meta: [MetaPlain(strings.playlistNewPending)],
          on: true,
          pending: true,
          onToggle: () {
            YoinHaptics.tick();
            s.unstageNewPlaylist(name);
          },
          leading: const _IconCover(icon: YoinSymbols.add, primary: true),
        ),
      if (s.single && s.hasLikedRow && query.isEmpty)
        _ToggleRow(
          key: const ValueKey('picker-liked'),
          title: strings.playlistFavorites,
          meta: const [],
          on: s.picks.likedOn,
          pending: s.picks.likedPending,
          onToggle: () {
            YoinHaptics.tick();
            s.toggleLiked();
          },
          leading: const _LikedCover(),
        ),
      if (s.single)
        for (final key in sections.savedIn)
          if (s.rows.containsKey(key)) playlistRow(key),
      _FindAndSort(key: const ValueKey('picker-find'), controller: _find, sort: s.sort, onSort: s.setSort),
      for (final key in others)
        if (s.rows.containsKey(key)) playlistRow(key),
      if (message != null)
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 20),
          child: Text(
            message,
            style: Theme.of(context).textTheme.bodyMedium!.copyWith(color: Theme.of(context).colorScheme.onSurfaceVariant),
          ),
        ),
    ];
  }
}

/// M3's drag handle, but saying what leaving does: a screen reader reads
/// "Close and save", and a tap closes the sheet and writes, as a swipe does.
class _SaveHandle extends StatelessWidget {
  const _SaveHandle({required this.onTap});
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final label = ComponentStrings.of(context).playlistCloseAndSave;
    return Semantics(
      button: true,
      label: label,
      excludeSemantics: true,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.only(top: 12, bottom: 4),
          child: SizedBox(
            width: 48,
            height: 24,
            child: Center(
              child: Container(
                width: 32,
                height: 4,
                decoration: BoxDecoration(
                  color: Theme.of(context).colorScheme.onSurfaceVariant.withValues(alpha: 0.4),
                  borderRadius: BorderRadius.circular(2),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// The sheet's head, fixed above the list: the title, a small loading
/// indicator just right of it while Saved in is still being read, and New
/// playlist at the end.
class _TitleRow extends StatelessWidget {
  const _TitleRow({required this.session, required this.onNewPlaylist});
  final PlaylistPickerSession session;
  final VoidCallback onNewPlaylist;

  @override
  Widget build(BuildContext context) {
    final strings = ComponentStrings.of(context);
    final theme = Theme.of(context);
    return ConstrainedBox(
      constraints: const BoxConstraints(minHeight: SheetTokens.playlistTitleRowHeight),
      child: Padding(
        padding: const EdgeInsets.only(left: SheetTokens.playlistTitleStart, right: SheetTokens.playlistTitleEnd),
        child: Row(
          children: [
            Flexible(
              child: Semantics(
                header: true,
                child: Text(
                  session.single ? strings.playlistSavedIn : strings.playlistSheetTitle,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: theme.textTheme.headlineSmall!.copyWith(
                    fontWeight: FontWeight.w600,
                    color: theme.colorScheme.onSurface,
                  ),
                ),
              ),
            ),
            AnimatedOpacity(
              opacity: session.checking ? 1 : 0,
              duration: const Duration(milliseconds: 200),
              child: session.checking
                  ? Padding(
                      padding: const EdgeInsets.only(left: 12),
                      child: Semantics(
                        label: strings.playlistChecking,
                        child: const YoinLoadingIndicator(size: SheetTokens.playlistCheckingIndicator),
                      ),
                    )
                  : const SizedBox.shrink(),
            ),
            const Spacer(),
            if (session.canCreate)
              TextButton.icon(
                onPressed: onNewPlaylist,
                icon: const Icon(YoinSymbols.add, size: 20),
                label: Text(strings.playlistNew, style: theme.textTheme.titleSmall),
              ),
          ],
        ),
      ),
    );
  }
}

class _FindAndSort extends StatelessWidget {
  const _FindAndSort({super.key, required this.controller, required this.sort, required this.onSort});
  final TextEditingController controller;
  final PlaylistPickerSort sort;
  final ValueChanged<PlaylistPickerSort> onSort;

  @override
  Widget build(BuildContext context) {
    final strings = ComponentStrings.of(context);
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    String label(PlaylistPickerSort s) => switch (s) {
      PlaylistPickerSort.recent => strings.playlistSortRecent,
      PlaylistPickerSort.alphabetical => strings.playlistSortAlphabetical,
    };
    return Padding(
      padding: const EdgeInsets.fromLTRB(SheetTokens.playlistFindPaddingH, 12, SheetTokens.playlistFindPaddingH, 8),
      child: Row(
        children: [
          Expanded(
            child: Container(
              constraints: const BoxConstraints(minHeight: SheetTokens.playlistFindHeight),
              padding: const EdgeInsets.only(left: 14, right: 4),
              decoration: ShapeDecoration(color: colors.surfaceContainerHighest, shape: const StadiumBorder()),
              child: Row(
                children: [
                  Icon(YoinSymbols.search, size: 20, color: colors.onSurfaceVariant),
                  const SizedBox(width: 10),
                  Expanded(
                    child: TextField(
                      controller: controller,
                      textInputAction: TextInputAction.search,
                      onSubmitted: (_) => FocusScope.of(context).unfocus(),
                      style: theme.textTheme.bodyLarge!.copyWith(color: colors.onSurface),
                      decoration: InputDecoration.collapsed(
                        hintText: strings.playlistFind,
                        hintStyle: theme.textTheme.bodyLarge!.copyWith(color: colors.onSurfaceVariant),
                      ),
                    ),
                  ),
                  ListenableBuilder(
                    listenable: controller,
                    builder: (context, _) => controller.text.isEmpty
                        ? const SizedBox(height: SheetTokens.playlistFindHeight)
                        : IconButton(
                            tooltip: strings.playlistClearFind,
                            onPressed: controller.clear,
                            icon: const Icon(YoinSymbols.close, size: 18),
                          ),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(width: 8),
          Builder(
            builder: (anchorContext) => Semantics(
              button: true,
              label: strings.playlistSortAction,
              child: Material(
                color: colors.surfaceContainerHighest,
                shape: const StadiumBorder(),
                clipBehavior: Clip.antiAlias,
                child: InkWell(
                  onTap: () async {
                    final chosen = await showYoinDropdownMenu<PlaylistPickerSort>(
                      context: anchorContext,
                      anchor: globalRectOf(anchorContext),
                      items: [
                        for (final option in PlaylistPickerSort.values)
                          YoinMenuItem(value: option, label: label(option), checked: option == sort),
                      ],
                    );
                    if (chosen != null && chosen != sort) onSort(chosen);
                  },
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(minHeight: SheetTokens.playlistFindHeight),
                    child: Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 16),
                      child: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Icon(YoinSymbols.sort, size: 18, color: colors.onSurfaceVariant),
                          const SizedBox(width: 6),
                          Text(label(sort), style: theme.textTheme.titleSmall!.copyWith(color: colors.onSurface)),
                        ],
                      ),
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

/// A row that is one checkbox to a screen reader: tap anywhere on it to toggle.
class _ToggleRow extends StatelessWidget {
  const _ToggleRow({
    super.key,
    required this.title,
    required this.meta,
    required this.on,
    required this.pending,
    required this.onToggle,
    required this.leading,
    this.enabled = true,
  });

  final String title;
  final List<MetaGroup> meta;
  final bool on;
  final bool pending;
  final bool enabled;
  final VoidCallback onToggle;
  final Widget leading;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final body = theme.textTheme.bodyLarge!;
    final titleStyle = body.copyWith(
      fontSize: (body.fontSize ?? 16) * SheetTokens.playlistRowTitleScale,
      color: theme.colorScheme.onSurface,
    );
    return Semantics(
      checked: on,
      enabled: enabled,
      value: pending ? ComponentStrings.of(context).playlistPendingChange : null,
      child: InkWell(
        onTap: enabled ? onToggle : null,
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: SheetTokens.playlistRowMinHeight),
          child: Padding(
            padding: const EdgeInsets.symmetric(
              horizontal: SheetTokens.playlistRowPaddingH,
              vertical: SheetTokens.playlistRowPaddingV,
            ),
            child: Row(
              children: [
                leading,
                Expanded(
                  child: Padding(
                    padding: const EdgeInsets.symmetric(horizontal: SheetTokens.playlistRowGap),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Text(title, maxLines: 2, overflow: TextOverflow.ellipsis, style: titleStyle),
                        if (meta.isNotEmpty)
                          Padding(
                            padding: const EdgeInsets.only(top: 2),
                            child: MetaLine(groups: meta, style: theme.textTheme.bodyMedium),
                          ),
                      ],
                    ),
                  ),
                ),
                ExcludeSemantics(child: PlaylistToggleMark(on: on, pending: pending, enabled: enabled)),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _PlaylistCover extends StatelessWidget {
  const _PlaylistCover({required this.row});
  final PlaylistPickerRow row;

  @override
  Widget build(BuildContext context) => row.cover == null
      ? const _IconCover(icon: YoinSymbols.playlist)
      : CoverArt(cover: row.cover, size: SheetTokens.playlistThumb, radius: ShapeTokens.thumb);
}

class _IconCover extends StatelessWidget {
  const _IconCover({required this.icon, this.primary = false});
  final IconData icon;
  final bool primary;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Container(
      width: SheetTokens.playlistThumb,
      height: SheetTokens.playlistThumb,
      decoration: BoxDecoration(
        color: primary ? colors.primaryContainer : colors.surfaceContainerHighest,
        borderRadius: BorderRadius.circular(ShapeTokens.thumb),
      ),
      child: Icon(icon, color: primary ? colors.onPrimaryContainer : colors.onSurfaceVariant),
    );
  }
}

/// Favorites' cover: the heart on a tertiary gradient.
class _LikedCover extends StatelessWidget {
  const _LikedCover();

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Container(
      width: SheetTokens.playlistThumb,
      height: SheetTokens.playlistThumb,
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(ShapeTokens.thumb),
        gradient: LinearGradient(
          colors: [colors.tertiaryContainer, Color.lerp(colors.tertiaryContainer, colors.tertiary, 0.4)!],
        ),
      ),
      child: Icon(YoinSymbols.favoriteFilled, size: 22, color: colors.onTertiaryContainer),
    );
  }
}

/// The row's mark (the Mac's cookie toggle, Spotify's ⊕): off, an outlined
/// circle with a plus; on, the circle morphs into the primary 12-sided cookie
/// on the spatial spring while the check grows in. A staged change carries a
/// tertiary dot.
class PlaylistToggleMark extends StatefulWidget {
  const PlaylistToggleMark({super.key, required this.on, required this.pending, this.enabled = true});
  final bool on;
  final bool pending;
  final bool enabled;

  @override
  State<PlaylistToggleMark> createState() => _PlaylistToggleMarkState();
}

class _PlaylistToggleMarkState extends State<PlaylistToggleMark> with SingleTickerProviderStateMixin {
  static final Morph _morph = Morph(MaterialShapes.circle, MaterialShapes.cookie12Sided);
  late final AnimationController _progress = AnimationController.unbounded(vsync: this, value: widget.on ? 1 : 0);

  @override
  void didUpdateWidget(PlaylistToggleMark old) {
    super.didUpdateWidget(old);
    if (old.on != widget.on) {
      _progress.animateWith(
        SpringSimulation(YoinSprings.fastSpatial, _progress.value, widget.on ? 1 : 0, _progress.velocity),
      );
    }
  }

  @override
  void dispose() {
    _progress.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Opacity(
      opacity: widget.enabled ? 1 : 0.6,
      child: SizedBox.square(
        dimension: SheetTokens.playlistMarkBox,
        child: AnimatedBuilder(
          animation: _progress,
          builder: (context, _) {
            final p = _progress.value;
            final s = p.clamp(0.0, 1.0);
            return Stack(
              alignment: Alignment.center,
              children: [
                Transform.rotate(
                  angle: 30 * s * 3.141592653589793 / 180,
                  child: Container(
                    width: SheetTokens.playlistMarkShape,
                    height: SheetTokens.playlistMarkShape,
                    decoration: ShapeDecoration(
                      color: Color.lerp(Colors.transparent, colors.primary, s),
                      shape: MorphBorder(_morph, p),
                    ),
                    foregroundDecoration: ShapeDecoration(
                      shape: CircleBorder(
                        side: BorderSide(
                          width: SheetTokens.playlistMarkStroke,
                          color: colors.onSurfaceVariant.withValues(alpha: 1 - s),
                        ),
                      ),
                    ),
                  ),
                ),
                Opacity(
                  opacity: 1 - s,
                  child: Icon(YoinSymbols.add, size: SheetTokens.playlistMarkGlyph, color: colors.onSurfaceVariant),
                ),
                Opacity(
                  opacity: s,
                  child: Transform.scale(
                    scale: 0.4 + 0.6 * s,
                    child: Icon(YoinSymbols.check, size: SheetTokens.playlistMarkGlyph, color: colors.onPrimary),
                  ),
                ),
                if (widget.pending)
                  Align(
                    alignment: Alignment.topRight,
                    child: Container(
                      key: const ValueKey('picker-pending-dot'),
                      width: SheetTokens.playlistPendingDot,
                      height: SheetTokens.playlistPendingDot,
                      padding: const EdgeInsets.all(1.5),
                      decoration: BoxDecoration(color: colors.surfaceContainer, shape: BoxShape.circle),
                      child: DecoratedBox(decoration: BoxDecoration(color: colors.tertiary, shape: BoxShape.circle)),
                    ),
                  ),
              ],
            );
          },
        ),
      ),
    );
  }
}

/// A playlist's name (New playlist, Rename): the confirm button is live once
/// the name isn't blank. Resolves with the trimmed name, or null.
Future<String?> showPlaylistNameDialog(
  BuildContext context, {
  required String title,
  required String label,
  required String confirmLabel,
  required String cancelLabel,
  String initial = '',
}) => showYoinDialog<String>(
  context: context,
  builder: (context) =>
      _NameDialog(title: title, label: label, confirmLabel: confirmLabel, cancelLabel: cancelLabel, initial: initial),
);

class _NameDialog extends StatefulWidget {
  const _NameDialog({
    required this.title,
    required this.label,
    required this.confirmLabel,
    required this.cancelLabel,
    required this.initial,
  });

  final String title;
  final String label;
  final String confirmLabel;
  final String cancelLabel;
  final String initial;

  @override
  State<_NameDialog> createState() => _NameDialogState();
}

class _NameDialogState extends State<_NameDialog> {
  late final _controller = TextEditingController(text: widget.initial);

  @override
  void initState() {
    super.initState();
    _controller.addListener(() => setState(() {}));
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  void _confirm() {
    final name = _controller.text.trim();
    if (name.isEmpty) return;
    Navigator.of(context).pop(name);
  }

  @override
  Widget build(BuildContext context) => AlertDialog(
    title: Text(widget.title),
    content: ExpressiveTextField(
      controller: _controller,
      label: widget.label,
      placeholder: '',
      textInputAction: TextInputAction.done,
      onSubmitted: (_) => _confirm(),
    ),
    actions: [
      TextButton(onPressed: () => Navigator.of(context).pop(), child: Text(widget.cancelLabel)),
      TextButton(onPressed: _controller.text.trim().isEmpty ? null : _confirm, child: Text(widget.confirmLabel)),
    ],
  );
}
