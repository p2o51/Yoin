import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/memory/memory_store.dart' show SongNote;
import '../nowplaying/closes_when_stale.dart';
import '../nowplaying/lyric_actions.dart';
import '../nowplaying/lyric_tools.dart';
import '../nowplaying/lyrics_selection.dart';
import '../nowplaying/now_playing_view_model.dart';
import '../nowplaying/nowplaying_strings.dart';
import '../nowplaying/sing_key.dart';
import '../nowplaying/sing_scope.dart';
import '../settings/settings_components.dart' show SpringReveal;
import '../sing/sing_controller.dart';
import '../sing/sing_strings.dart';
import '../theme/motion.dart';
import '../ui/component/desktop_context_menu.dart';
import '../ui/component/translate_symbol.dart';
import 'desktop_player_sheets.dart';
import 'desktop_strings.dart';
import 'desktop_tip.dart';
import 'desktop_title_row.dart' show DesktopRoundKey;

/// The desktop lyric tools' measures (desktopApp LyricsTools.kt, RightPanel.kt, FocusMode.kt).
abstract final class DesktopLyricToolsMetrics {
  /// The pill's keys: at the panel's foot, and beside Focus's leave key.
  static const double panelKey = 36;
  static const double focusKey = 40;
  static const double icon = 20;
  /// The open vocal level's width, in keys.
  static const double singCapsule = 124 / 52;
  static const double pillPadding = 4;
  static const double keyGap = 2;

  /// The pill over the panel's bottom edge, and the list's fade above it.
  static const double panelBottom = 14;
  static const double listFade = 96;

  /// Focus: the pill's fill over the room, and its distance to the leave key.
  static const double focusFillAlpha = 0.8;
  static const double focusExitGap = 8;

  /// Select mode's Done and count.
  static const double donePadding = 14;
  static const double countMinWidth = 52;
  static const double countPadding = 8;

  /// "No lyrics available" and its two keys.
  static const double emptyGap = 12;
  static const double emptyKeysGap = 8;
  static const double emptyKeysReserve = 60;

  /// How long the count stays in the error colour after a tap a full pick refused.
  static const Duration limitNudge = selectLimitNudge;

  /// The search surface grows out of a square this large at a right click.
  static const double menuOrigin = 36;
}

/// Where the desktop shell shows lyrics now.
enum DesktopLyricSurface { panel, focus }

/// The lyric tools of the desktop shell, one for the window: the panel's Lyrics page and Focus show the same song,
/// so they share select mode, the follow flag and what the keys do ([LyricActions]). Held by the shell, which says
/// which of the two is on screen: select mode ends when that changes, with the song, or with other lyrics.
class DesktopLyricSession extends ChangeNotifier {
  DesktopLyricSession({
    required WidgetRef ref,
    required BuildContext Function() context,
    required bool Function() mounted,
    required List<SongNote> Function() notes,
  }) {
    actions = LyricActions(
      ref: ref,
      tools: tools,
      context: context,
      mounted: mounted,
      notes: notes,
      sheetContext: () => sheets.sheetContext,
    )..addListener(_refresh);
    tools.addListener(_onTools);
  }

  final ValueNotifier<bool> follow = ValueNotifier(true);
  late final LyricToolsController tools = LyricToolsController(autoFollow: follow);
  late final LyricActions actions;

  /// The search, the editor and the share sheet, over Focus too.
  final DesktopPlayerSheetsController sheets = DesktopPlayerSheetsController();

  NowPlayingUiState _state = const NowPlayingIdle();
  DesktopLyricSurface? _surface;
  bool _nudging = false;
  Timer? _nudge;

  bool get selecting => tools.selection.active;

  /// A tap just tried to grow a full pick.
  bool get nudging => _nudging;

  /// The song's lyrics were read and there are none.
  bool get noLyrics => switch (_state) {
    NowPlayingContent(lyrics: LyricsReady(:final sheet)) => sheet.isEmpty,
    _ => false,
  };

  bool get canTranslate => tools.actions.hasLyrics && !tools.actions.busy;
  bool get canCopy => selecting && tools.selection.selected.isNotEmpty;

  /// The player's state or the surface showing its lyrics changed.
  void sync(NowPlayingUiState state, DesktopLyricSurface? surface) {
    final moved = surface != _surface;
    _state = state;
    _surface = surface;
    if (moved) tools.selection.exit();
    actions.syncSelection(state, onScreen: surface != null);
    _refresh();
  }

  void _refresh() {
    tools.actions = actions.actionsFor(_state);
    notifyListeners();
  }

  void _onTools() {
    if (!selecting) _setNudging(false);
    notifyListeners();
  }

  /// A full pick refused a line.
  void onSelectLimit() {
    _setNudging(true);
    _nudge = Timer(DesktopLyricToolsMetrics.limitNudge, () {
      _setNudging(false);
      notifyListeners();
    });
    notifyListeners();
  }

  void _setNudging(bool value) {
    _nudge?.cancel();
    _nudging = value;
  }

  /// The song playing now has [lyrics], as when a line's menu opened on them.
  bool _shows(String songKey, LyricsState lyrics) => switch (_state) {
    NowPlayingContent(songKey: final now, lyrics: final its) => now == songKey && its == lyrics,
    _ => false,
  };

  /// A right click on line [index]: its menu at [position]. It speaks for that line, so it closes with the song or
  /// its lyrics.
  void openLineMenu(BuildContext context, int index, Offset position) {
    final state = _state;
    if (state is! NowPlayingContent || state.lyrics is! LyricsReady) return;
    final sheet = (state.lyrics as LyricsReady).sheet;
    if (index >= sheet.rows.length) return;
    final row = sheet.rows[index];
    final selection = tools.selection;
    // On a picked line the menu speaks for the whole pick, elsewhere for that line alone.
    final picked = selecting && selection.selected.contains(index);
    final many = picked && selection.selected.length > 1;
    final strings = NowPlayingStrings.of(context);
    final words = DesktopStrings.of(context);
    final from = Rect.fromCenter(
      center: position,
      width: DesktopLyricToolsMetrics.menuOrigin,
      height: DesktopLyricToolsMetrics.menuOrigin,
    );
    unawaited(
      showDesktopContextMenu(
        context,
        position: position,
        builder: (_) => ClosesWhenStale(
          listenable: this,
          stale: () => !_shows(state.songKey, state.lyrics),
          close: (context) => DesktopContextMenuScope.maybeOf(context)?.close(),
          child: DesktopMenu(
            semanticLabel: row.text,
            groups: [
              [
                if (row.startMs case final at?)
                  DesktopMenuAction(
                    icon: YoinSymbols.playArrow,
                    label: words.lyricsPlayFromHere,
                    onTap: () {
                      follow.value = true;
                      actions.ref.read(nowPlayingViewModelProvider.notifier).seekTo(at);
                    },
                  ),
              ],
              [
                DesktopMenuAction(
                  icon: YoinSymbols.copy,
                  label: many ? strings.cdCopyLyrics : words.lyricsCopyLine,
                  onTap: () => actions.copy(state, sheet, only: many ? null : index),
                ),
                DesktopMenuAction(
                  icon: YoinSymbols.share,
                  label: words.lyricsShareImage,
                  onTap: () => actions.share(state, sheet, only: picked ? null : index),
                ),
                if (!selecting)
                  DesktopMenuAction(
                    icon: YoinSymbols.check,
                    label: strings.cdSelectLyrics,
                    onTap: () {
                      tools.select();
                      selection.toggle(index);
                    },
                  ),
                DesktopMenuAction(
                  icon: YoinSymbols.translate,
                  label: strings.cdTranslateLyrics,
                  checked: state.showTranslation,
                  onTap: () {
                    if (canTranslate) tools.actions.onTranslate();
                  },
                ),
              ],
              [
                DesktopMenuAction(
                  icon: YoinSymbols.search,
                  label: strings.cdSearchLyrics,
                  onTap: () {
                    if (!tools.actions.busy) tools.actions.onSearch(from);
                  },
                ),
                DesktopMenuAction(icon: YoinSymbols.edit, label: strings.cdEditLyrics, onTap: edit),
              ],
            ],
          ),
        ),
      ),
    );
  }

  /// The LRC editor (out of select mode first).
  void edit() {
    if (tools.actions.busy) return;
    tools.selection.exit();
    tools.actions.onEdit();
  }

  @override
  void dispose() {
    _nudge?.cancel();
    actions
      ..removeListener(_refresh)
      ..dispose();
    tools
      ..removeListener(_onTools)
      ..dispose();
    sheets.dispose();
    follow.dispose();
    super.dispose();
  }
}

/// The lyric tools as a pill of round keys (desktopApp LyricsToolPill): Search, Translate, Back to the current line
/// (while the list doesn't follow), Select; in select mode Done, "3 / 15", Copy, Share, Edit. The two rows change
/// places by unfolding, so the pill's width glides from one to the other.
class DesktopLyricToolPill extends StatelessWidget {
  const DesktopLyricToolPill({
    super.key,
    required this.session,
    this.keySize = DesktopLyricToolsMetrics.panelKey,
    this.fillAlpha = 1,
    this.tipAbove = false,
    this.singOnly = false,
  });

  final DesktopLyricSession session;
  final double keySize;
  final double fillAlpha;
  final bool tipAbove;

  /// The song has no lyrics: only the Sing key.
  final bool singOnly;

  @override
  Widget build(BuildContext context) => SingHost(child: Builder(builder: _pill));

  Widget _pill(BuildContext context) => ListenableBuilder(
    listenable: Listenable.merge([session, session.follow]),
    builder: (context, _) {
      final colors = Theme.of(context).colorScheme;
      final selecting = session.selecting;
      Widget row(bool visible, Widget child) => IgnorePointer(
        ignoring: !visible,
        child: ExcludeFocus(
          excluding: !visible,
          child: ExcludeSemantics(
            excluding: !visible,
            child: SpringReveal(axis: Axis.horizontal, visible: visible, child: child),
          ),
        ),
      );
      return Material(
        color: colors.surfaceContainerHighest.withValues(alpha: fillAlpha),
        shape: const StadiumBorder(),
        child: Padding(
          padding: const EdgeInsets.all(DesktopLyricToolsMetrics.pillPadding),
          child: SizedBox(
            height: keySize,
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                row(!selecting, _tools(context)),
                row(selecting, _pick(context)),
              ],
            ),
          ),
        ),
      );
    },
  );

  /// Sing, before the lyric keys: a round key like them that opens into the vocal level (desktopApp SingControl).
  Widget _sing(BuildContext context, SingUi sing) {
    final colors = Theme.of(context).colorScheme;
    final enabled = sing.state.enabled;
    return SingOpening(
      on: sing.on,
      builder: (context, open) => DesktopTip(
        label: singKeyLabel(sing, SingStrings.of(context)),
        above: tipAbove,
        child: SingKey(
          ui: sing,
          open: open,
          width: keySize + (keySize * DesktopLyricToolsMetrics.singCapsule - keySize) * open,
          size: keySize,
          corner: 0.5,
          iconSize: DesktopLyricToolsMetrics.icon,
          color: enabled ? colors.secondaryContainer : colors.secondaryContainer.withValues(alpha: 0),
          contentColor: enabled ? colors.onSecondaryContainer : colors.onSurface,
          // The pill itself is surfaceContainerHighest.
          trackColor: colors.surfaceContainerLow,
          // As long as on the Mac.
          flash: const Duration(milliseconds: 1200),
        ),
      ),
    );
  }

  DesktopRoundKey _key(
    String key,
    IconData icon,
    String label,
    VoidCallback onTap, {
    bool enabled = true,
    bool selected = false,
    Widget Function(Color? color, double size)? symbol,
    String? shortcut,
  }) => DesktopRoundKey(
    key: ValueKey(key),
    icon: icon,
    label: label,
    onTap: onTap,
    enabled: enabled,
    selected: selected,
    symbol: symbol,
    shortcut: shortcut,
    tipAbove: tipAbove,
    dense: true,
    size: keySize,
    iconSize: DesktopLyricToolsMetrics.icon,
  );

  Widget _tools(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final actions = session.tools.actions;
    const gap = SizedBox(width: DesktopLyricToolsMetrics.keyGap);
    final sing = SingScope.maybeOf(context)?.ui;
    final keys = Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Builder(
          builder: (context) => _key(
            'lyrics-tool-search',
            YoinSymbols.search,
            strings.cdSearchLyrics,
            () => actions.onSearch(_rectOf(context)),
            enabled: !actions.busy,
          ),
        ),
        gap,
        _key(
          'lyrics-tool-translate',
          YoinSymbols.translate,
          strings.cdTranslateLyrics,
          () {
            if (session.canTranslate) actions.onTranslate();
          },
          enabled: actions.hasLyrics && (!actions.busy || actions.translating),
          selected: actions.showTranslation,
          symbol: (color, size) => TranslateSymbol(translating: actions.translating, color: color, size: size),
          shortcut: 'Ctrl T',
        ),
        SpringReveal(
          axis: Axis.horizontal,
          visible: actions.hasSyncedLyrics && !session.follow.value,
          child: Padding(
            padding: const EdgeInsetsDirectional.only(start: DesktopLyricToolsMetrics.keyGap),
            child: _key(
              'lyrics-tool-recenter',
              YoinSymbols.recenter,
              strings.cdReturnCurrentLine,
              () => session.follow.value = true,
            ),
          ),
        ),
        gap,
        _key(
          'lyrics-tool-select',
          YoinSymbols.check,
          strings.cdSelectLyrics,
          session.tools.select,
          enabled: actions.hasLyrics && !actions.busy,
        ),
      ],
    );
    if (sing == null) return keys;
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        _sing(context, sing),
        // Without lyrics Sing is all there is for the pill to do: the page offers the search and the editor.
        ExcludeFocus(
          excluding: singOnly,
          child: ExcludeSemantics(
            excluding: singOnly,
            child: SpringReveal(
              axis: Axis.horizontal,
              visible: !singOnly,
              child: Row(mainAxisSize: MainAxisSize.min, children: [gap, keys]),
            ),
          ),
        ),
      ],
    );
  }

  Widget _pick(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final theme = Theme.of(context);
    final selection = session.tools.selection;
    final actions = session.tools.actions;
    final count = selection.selected.length;
    final done = DesktopStrings.of(context).done;
    const gap = SizedBox(width: DesktopLyricToolsMetrics.keyGap);
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        DesktopTip(
          label: done,
          shortcut: 'Esc',
          above: tipAbove,
          child: FilledButton(
            key: const ValueKey('lyrics-select-close'),
            onPressed: selection.exit,
            style: FilledButton.styleFrom(
              minimumSize: Size(0, keySize),
              padding: const EdgeInsets.symmetric(horizontal: DesktopLyricToolsMetrics.donePadding),
              tapTargetSize: MaterialTapTargetSize.shrinkWrap,
            ),
            child: Text(done),
          ),
        ),
        gap,
        Container(
          constraints: const BoxConstraints(minWidth: DesktopLyricToolsMetrics.countMinWidth),
          padding: const EdgeInsets.symmetric(horizontal: DesktopLyricToolsMetrics.countPadding),
          alignment: Alignment.center,
          child: _Count(
            text: strings.lyricsSelectCount(count, selection.maxLines),
            nudging: session.nudging,
            style: theme.textTheme.labelLarge!,
          ),
        ),
        gap,
        _key(
          'lyrics-select-copy',
          YoinSymbols.copy,
          strings.cdCopyLyrics,
          actions.onCopy,
          enabled: count > 0,
          shortcut: 'Ctrl C',
        ),
        gap,
        _key('lyrics-select-share', YoinSymbols.share, strings.cdShareLyricsImage, actions.onShare, enabled: count > 0),
        gap,
        _key('lyrics-select-edit', YoinSymbols.edit, strings.cdEditLyrics, session.edit, enabled: !actions.busy),
      ],
    );
  }
}

/// [context]'s box in the window: the search surface grows out of it.
Rect? _rectOf(BuildContext context) {
  final box = context.findRenderObject();
  return box is RenderBox && box.hasSize ? box.localToGlobal(Offset.zero) & box.size : null;
}

/// "3 / 15", in the error colour for a moment when a full pick refuses a line.
class _Count extends StatefulWidget {
  const _Count({required this.text, required this.nudging, required this.style});

  final String text;
  final bool nudging;
  final TextStyle style;

  @override
  State<_Count> createState() => _CountState();
}

class _CountState extends State<_Count> with SingleTickerProviderStateMixin {
  late final SpringValue _error = SpringValue(
    vsync: this,
    initial: widget.nudging ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );

  @override
  void didUpdateWidget(_Count old) {
    super.didUpdateWidget(old);
    if (old.nudging == widget.nudging) return;
    final target = widget.nudging ? 1.0 : 0.0;
    MediaQuery.disableAnimationsOf(context) ? _error.snapTo(target) : _error.animateTo(target);
  }

  @override
  void dispose() {
    _error.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return AnimatedBuilder(
      animation: _error.animation,
      builder: (context, _) => Text(
        widget.text,
        key: const ValueKey('lyrics-select-count'),
        maxLines: 1,
        softWrap: false,
        style: widget.style.copyWith(
          color: Color.lerp(colors.onSurfaceVariant, colors.error, _error.value.clamp(0.0, 1.0)),
          fontFeatures: const [FontFeature.tabularFigures()],
        ),
      ),
    );
  }
}

/// The panel's pill at the foot of the Lyrics page; while the song has no lyrics only its Sing key, or nothing where
/// the song can't be sung (the page itself offers the search and the editor then).
class DesktopPanelLyricTools extends ConsumerWidget {
  const DesktopPanelLyricTools({super.key, required this.session});

  final DesktopLyricSession session;

  @override
  Widget build(BuildContext context, WidgetRef ref) => ListenableBuilder(
    listenable: session,
    builder: (context, _) {
      final noLyrics = session.noLyrics;
      final sings = ref.watch(singControllerProvider.select((s) => s.shown));
      return DesktopFadeIn(
        visible: !noLyrics || sings,
        child: Padding(
          padding: const EdgeInsets.only(bottom: DesktopLyricToolsMetrics.panelBottom),
          // A pick's bar in a large text size gives rather than leaving the panel.
          child: FittedBox(
            fit: BoxFit.scaleDown,
            child: DesktopLyricToolPill(session: session, tipAbove: true, singOnly: noLyrics),
          ),
        ),
      );
    },
  );
}

/// [child] shown or gone on the effects spring; gone it takes no press or focus and says nothing.
class DesktopFadeIn extends StatefulWidget {
  const DesktopFadeIn({super.key, required this.visible, this.floor, required this.child});

  final bool visible;

  /// At least this much of it shows (Focus: the bar's own fade).
  final Animation<double>? floor;
  final Widget child;

  @override
  State<DesktopFadeIn> createState() => _DesktopFadeInState();
}

class _DesktopFadeInState extends State<DesktopFadeIn> with SingleTickerProviderStateMixin {
  late final SpringValue _shown = SpringValue(
    vsync: this,
    initial: widget.visible ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );

  @override
  void didUpdateWidget(DesktopFadeIn old) {
    super.didUpdateWidget(old);
    if (old.visible == widget.visible) return;
    final target = widget.visible ? 1.0 : 0.0;
    MediaQuery.disableAnimationsOf(context) ? _shown.snapTo(target) : _shown.animateTo(target);
  }

  @override
  void dispose() {
    _shown.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: Listenable.merge([_shown.animation, ?widget.floor]),
    child: widget.child,
    builder: (context, child) {
      final own = _shown.value.clamp(0.0, 1.0);
      final floor = (widget.floor?.value ?? 0).clamp(0.0, 1.0);
      final alpha = own > floor ? own : floor;
      final gone = !widget.visible && alpha < 0.01;
      return IgnorePointer(
        ignoring: gone,
        child: ExcludeSemantics(
          // In Focus the keys only rest: a screen reader and Tab still find them.
          excluding: gone && widget.floor == null,
          child: ExcludeFocus(
            excluding: gone && widget.floor == null,
            child: Opacity(opacity: alpha, child: child),
          ),
        ),
      );
    },
  );
}

/// Focus's pill beside the leave key: it comes and goes with the bar ([bar]), and stays while lines are being
/// picked or one of its keys has the keyboard.
class DesktopFocusLyricTools extends StatefulWidget {
  const DesktopFocusLyricTools({super.key, required this.session, required this.bar});

  final DesktopLyricSession session;
  final Animation<double> bar;

  @override
  State<DesktopFocusLyricTools> createState() => _DesktopFocusLyricToolsState();
}

class _DesktopFocusLyricToolsState extends State<DesktopFocusLyricTools> {
  bool _keyed = false;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: widget.session,
    child: Focus(
      canRequestFocus: false,
      skipTraversal: true,
      includeSemantics: false,
      onFocusChange: (focused) {
        final keyed = focused && FocusManager.instance.highlightMode == FocusHighlightMode.traditional;
        if (keyed != _keyed) setState(() => _keyed = keyed);
      },
      child: DesktopLyricToolPill(
        session: widget.session,
        keySize: DesktopLyricToolsMetrics.focusKey,
        fillAlpha: DesktopLyricToolsMetrics.focusFillAlpha,
      ),
    ),
    builder: (context, child) =>
        DesktopFadeIn(visible: widget.session.selecting || _keyed, floor: widget.bar, child: child!),
  );
}

/// Under "No lyrics available": Search lyrics, and Add lyrics (the LRC editor, to paste into).
class DesktopNoLyricsKeys extends StatelessWidget {
  const DesktopNoLyricsKeys({super.key, required this.session});

  final DesktopLyricSession session;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: session,
    builder: (context, _) {
      final strings = NowPlayingStrings.of(context);
      final busy = session.tools.actions.busy;
      return Wrap(
        alignment: WrapAlignment.center,
        spacing: DesktopLyricToolsMetrics.emptyKeysGap,
        runSpacing: DesktopLyricToolsMetrics.emptyKeysGap,
        children: [
          Builder(
            builder: (context) => FilledButton.tonal(
              key: const ValueKey('lyrics-empty-search'),
              onPressed: busy ? null : () => session.tools.actions.onSearch(_rectOf(context)),
              child: Text(strings.cdSearchLyrics),
            ),
          ),
          TextButton(
            key: const ValueKey('lyrics-empty-add'),
            onPressed: busy ? null : session.edit,
            child: Text(strings.cdAddLyrics),
          ),
        ],
      );
    },
  );
}
