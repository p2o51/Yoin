import 'dart:math' as math;
import 'dart:ui' show lerpDouble;

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../theme/motion.dart';
import '../ui/component/translate_symbol.dart';
import 'focus_idle.dart';
import 'lyrics_selection.dart';
import 'now_playing_chrome.dart';
import 'nowplaying_strings.dart';
import 'sing_key.dart';
import 'sing_scope.dart';

/// The lyric tools' geometry (LyricsActionBar.kt, NowPlayingScreen.kt; not in
/// tokens.dart yet — the Kotlin side has them as private vals).
abstract final class LyricToolsMetrics {
  /// A key in the bottom accessory.
  static const double keySize = 52;

  /// The dense two-column form's keys (phone landscape: 48, never under the 44 line).
  static const double denseKeySize = NowPlayingChrome.denseControlSize;

  /// The key's corner, as a share of its size.
  static const double cornerShare = 0.31;

  /// Between two keys (LyricsKeyGap; it gives down to NowPlayingChrome.lyricsKeyMinGap first).
  static const double keyGap = NowPlayingChrome.lyricsKeyGap;

  /// M3 ButtonGroupDefaults.ExpandedRatio: what a pressed key gains of its width.
  static const double expandedRatio = 0.15;

  /// The incoming bar's scale as the tools ⇄ select bar cross-fade.
  static const double swapScaleFrom = 0.92;

  /// The phone's Expanded accessory slot the tools stand in (ExpandedAccessoryHeight).
  static const double expandedAccessory = 68;

  /// Auto-immersive (design.md "自动沉浸", owner 2026-10-05: 5 s read as sluggish).
  static const int idleMs = 3000;

  /// The fade below which the tools count as gone (their hit area and semantics go with them).
  static const double goneBelow = 0.001;
}

/// Whether the lyric tools may step away (lyricToolsIdleEligible): playing
/// synced lyrics that follow the playhead, on the Lyrics page, with the tools
/// on screen — and not while lines are being picked, nor with Sing on ([singEnabled]: its level is one of the tools).
///
/// Never while a screen reader runs ([screenReader], MediaQuery.accessibleNavigation): it explores by
/// touch and sends the app no taps, so nothing would bring the tools back (Android PR #334).
bool lyricToolsIdleEligible({
  required bool isPlaying,
  required bool hasSyncedLyrics,
  required bool autoScroll,
  required bool lyricsPageSelected,
  required bool toolsOnScreen,
  required bool selectingLines,
  bool singEnabled = false,
  bool screenReader = false,
}) =>
    isPlaying &&
    hasSyncedLyrics &&
    autoScroll &&
    lyricsPageSelected &&
    toolsOnScreen &&
    !selectingLines &&
    !singEnabled &&
    !screenReader;

/// Each key's width with its press (0 at rest, 1 held, overshoot allowed):
/// the pressed key gains [LyricToolsMetrics.expandedRatio] of its width from
/// its neighbours (both halves for a middle key, all from the one beside an
/// end key). The row's total stays put; no width goes below zero
/// (lyricsKeyWidths).
List<double> lyricsKeyWidths(int count, double key, double Function(int index) press) {
  final widths = List<double>.filled(count, key);
  if (count > 1) {
    for (var i = 0; i < count; i++) {
      final growth = press(i) * LyricToolsMetrics.expandedRatio * key;
      if (growth == 0) continue;
      widths[i] += growth;
      if (i == 0) {
        widths[1] -= growth;
      } else if (i == count - 1) {
        widths[i - 1] -= growth;
      } else {
        widths[i - 1] -= growth / 2;
        widths[i + 1] -= growth / 2;
      }
    }
  }
  return [for (final w in widths) w < 0 ? 0 : w];
}

/// What the tools do; set by the Now Playing screen each build.
@immutable
final class LyricToolsActions {
  const LyricToolsActions({
    required this.hasLyrics,
    required this.hasSyncedLyrics,
    required this.busy,
    required this.onSearch,
    required this.onEdit,
    this.translating = false,
    this.showTranslation = false,
    this.onTranslate = _noop,
    required this.onCopy,
    required this.onShare,
    this.onBeforeSelect,
  });

  static const none = LyricToolsActions(
    hasLyrics: false,
    hasSyncedLyrics: false,
    busy: false,
    onSearch: _noopFrom,
    onEdit: _noop,
    onCopy: _noop,
    onShare: _noop,
  );

  static void _noop() {}
  static void _noopFrom(Rect? from) {}

  final bool hasLyrics;
  final bool hasSyncedLyrics;

  /// A lyrics action (search apply, editor apply) is running: the keys wait.
  final bool busy;

  /// A translation is being looked up: the Translate key stays lit (taps wait).
  final bool translating;

  /// The translation shows under the lines (the desktop's Translate key is selected then).
  final bool showTranslation;

  /// Search, with the key's global rect: the search surface grows out of it.
  final void Function(Rect? from) onSearch;

  /// Translate: a translation looked up (the lyrics' source, a switch, Gemini), or the layer shown / hidden.
  final VoidCallback onTranslate;

  /// The LRC editor (the ✓ with no lines yet, and select mode's Edit).
  final VoidCallback onEdit;
  final VoidCallback onCopy;
  final VoidCallback onShare;

  /// Runs before select mode opens (the enlarged phone's tab-row tools expand the stage first).
  final VoidCallback? onBeforeSelect;
}

/// The lyric tools' shared state for one player: select mode, the
/// auto-immersive idle count and the follow flag the Recenter key reads.
class LyricToolsController extends ChangeNotifier {
  LyricToolsController({required this.autoFollow}) {
    selection.addListener(notifyListeners);
    idle.addListener(_syncHidden);
  }

  final ValueNotifier<bool> autoFollow;
  final LyricsSelection selection = LyricsSelection();
  final FocusIdle idle = FocusIdle(idleMs: LyricToolsMetrics.idleMs);
  LyricToolsActions _actions = LyricToolsActions.none;

  /// Fully stepped away: [idle] AND faded to nothing (Android LyricToolsIdleState.hidden). [idle] is where
  /// the tools are heading; this is whether they are gone. Tap routing reads this: while any part of the
  /// tools still shows (the fade out), a tap on a key is that key's (2026-11-25 QA: a tap on a key that was
  /// plainly still fading did nothing, and the tools seemed to take taps only for a moment after a scroll).
  /// Only once hidden do the keys give up their hit area and semantics, and the first tap where they stood
  /// only brings them back.
  final ValueNotifier<bool> hidden = ValueNotifier(false);
  double _shown = 1;

  /// The tools' fade (1 shown → 0 gone), as [LyricToolsBar] draws it.
  void reportShown(double shown) {
    _shown = shown;
    _syncHidden();
  }

  void _syncHidden() {
    final next = idle.idle && _shown <= LyricToolsMetrics.goneBelow;
    if (next != hidden.value) hidden.value = next;
  }

  /// A key holds input focus (a keyboard, a switch): the tools stay while it does — no pointer touches
  /// the player then, and a focused key must not vanish under its focus ring (Android holdAwake).
  void holdAwake(bool held) => idle.hold(held);

  LyricToolsActions get actions => _actions;

  set actions(LyricToolsActions value) {
    final changed =
        value.hasLyrics != _actions.hasLyrics ||
        value.hasSyncedLyrics != _actions.hasSyncedLyrics ||
        value.busy != _actions.busy ||
        value.translating != _actions.translating ||
        value.showTranslation != _actions.showTranslation;
    _actions = value;
    if (changed) notifyListeners();
  }

  /// The ✓: select mode, or the LRC editor while there are no lines to pick.
  void select() {
    if (!_actions.hasLyrics) {
      _actions.onEdit();
      return;
    }
    _actions.onBeforeSelect?.call();
    selection.enter();
  }

  /// Back while picking leaves the mode (and nothing else).
  bool handleBack() {
    if (!selection.active) return false;
    selection.exit();
    return true;
  }

  @override
  void dispose() {
    selection
      ..removeListener(notifyListeners)
      ..dispose();
    idle
      ..removeListener(_syncHidden)
      ..dispose();
    hidden.dispose();
    super.dispose();
  }
}

/// Hands the player's [LyricToolsController] to the tools and the full lyric list.
class LyricToolsScope extends InheritedWidget {
  const LyricToolsScope({super.key, required this.controller, required super.child});

  final LyricToolsController controller;

  static LyricToolsController? maybeOf(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<LyricToolsScope>()?.controller;

  @override
  bool updateShouldNotify(LyricToolsScope old) => old.controller != controller;
}

/// The lyric tools, or — in select mode — the selection actions, in the same
/// slot (LyricsTools): cross-faded on the effects spring, the incoming one
/// growing from 0.92 on the standard spatial spring. Idle, they fade away on
/// the effects spring; a key still fading takes its tap. Fully faded
/// ([LyricToolsController.hidden]) they give up their hit area and
/// semantics: where they fade in place (the tab row) the first tap on them
/// only wakes them (lyricToolsInPlaceWakeGuard; the player's touch tracker
/// wakes them), where their slot collapses [LyricToolsWakeGuard] takes it.
class LyricToolsBar extends StatefulWidget {
  const LyricToolsBar({super.key, this.iconSize = LyricToolsMetrics.keySize});

  final double iconSize;

  @override
  State<LyricToolsBar> createState() => _LyricToolsBarState();
}

class _LyricToolsBarState extends State<LyricToolsBar> with TickerProviderStateMixin {
  LyricToolsController? _controller;
  late final SpringValue _swap = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultEffects);
  late final SpringValue _swapScale = SpringValue(vsync: this, initial: 1, spring: YoinSprings.standardDefaultSpatial);
  late final SpringValue _shown = SpringValue(vsync: this, initial: 1, spring: YoinSprings.defaultEffects);
  bool _selecting = false;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final next = LyricToolsScope.maybeOf(context);
    if (next == _controller) return;
    _controller?.removeListener(_onChange);
    _controller?.idle.removeListener(_onIdle);
    _controller = next;
    next?.addListener(_onChange);
    next?.idle.addListener(_onIdle);
    _selecting = next?.selection.active ?? false;
    _swap.snapTo(_selecting ? 1 : 0);
    _shown.snapTo(next?.idle.idle ?? false ? 0 : 1);
    next?.reportShown(_shown.value);
  }

  @override
  void initState() {
    super.initState();
    _shown.animation.addListener(_onShown);
  }

  void _onShown() => _controller?.reportShown(_shown.value);

  bool get _reduced => MediaQuery.disableAnimationsOf(context);

  void _onChange() {
    if (!mounted) return;
    final selecting = _controller?.selection.active ?? false;
    if (selecting != _selecting) {
      _selecting = selecting;
      if (_reduced) {
        _swap.snapTo(selecting ? 1 : 0);
        _swapScale.snapTo(1);
      } else {
        _swap.animateTo(selecting ? 1 : 0);
        _swapScale
          ..snapTo(LyricToolsMetrics.swapScaleFrom)
          ..animateTo(1);
      }
    }
    setState(() {});
  }

  void _onIdle() {
    if (!mounted) return;
    final target = (_controller?.idle.idle ?? false) ? 0.0 : 1.0;
    if (_reduced) {
      _shown.snapTo(target);
    } else {
      _shown.animateTo(target);
    }
  }

  @override
  void dispose() {
    _shown.animation.removeListener(_onShown);
    _controller?.removeListener(_onChange);
    _controller?.idle.removeListener(_onIdle);
    _swap.dispose();
    _swapScale.dispose();
    _shown.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final controller = _controller;
    if (controller == null) return SizedBox(height: widget.iconSize);
    final selection = controller.selection;
    final actions = controller.actions;
    final tools = ValueListenableBuilder<bool>(
      valueListenable: controller.autoFollow,
      builder: (context, following, _) => LyricsActionBar(
        iconSize: widget.iconSize,
        busy: actions.busy,
        translating: actions.translating,
        canTranslate: actions.hasLyrics,
        onTranslate: actions.onTranslate,
        canSelect: actions.hasLyrics,
        canRecenter: !following && actions.hasSyncedLyrics,
        onSearch: actions.onSearch,
        onSelect: controller.select,
        onRecenter: () => controller.autoFollow.value = true,
      ),
    );
    final bar = LyricsSelectionBar(
      iconSize: widget.iconSize,
      selectedCount: selection.selected.length,
      onClose: selection.exit,
      onCopy: actions.onCopy,
      onShare: actions.onShare,
      onEdit: () {
        selection.exit();
        actions.onEdit();
      },
    );
    final swapped = AnimatedBuilder(
      animation: Listenable.merge([_swap.animation, _swapScale.animation]),
      builder: (context, _) {
        final t = _swap.value.clamp(0.0, 1.0);
        final s = _swapScale.value;
        Widget side(Widget child, double alpha, bool incoming, bool active) => IgnorePointer(
          ignoring: !active,
          child: ExcludeSemantics(
            excluding: !active,
            child: Opacity(
              opacity: alpha,
              child: Transform.scale(scale: incoming ? s : 1, alignment: Alignment.centerLeft, child: child),
            ),
          ),
        );
        return Stack(
          alignment: AlignmentDirectional.centerStart,
          children: [
            if (t < 0.999) side(tools, 1 - t, !_selecting, !_selecting),
            if (t > 0.001) side(bar, t, _selecting, _selecting),
          ],
        );
      },
    );
    // A key that holds input focus keeps the tools (Android holdAwake).
    final focusable = Focus(
      canRequestFocus: false,
      skipTraversal: true,
      onFocusChange: controller.holdAwake,
      child: swapped,
    );
    return ValueListenableBuilder<bool>(
      valueListenable: controller.hidden,
      child: AnimatedBuilder(
        animation: _shown.animation,
        child: focusable,
        builder: (context, child) => Opacity(opacity: _shown.value.clamp(0.0, 1.0), child: child),
      ),
      // Gone: no hit area, nothing announced. In place, the tap where they stood is absorbed (it only
      // wakes them); in a slot that collapses, LyricToolsWakeGuard takes it.
      builder: (context, hidden, child) => AbsorbPointer(
        absorbing: hidden,
        child: ExcludeSemantics(excluding: hidden, child: child),
      ),
    );
  }
}

/// The lyric tools (LyricsActionBar, owner 2026-11-27): Search · Translate · Back to the current line ·
/// ✓ Select, Select at the row's right end; no Share key (lyrics share from select mode). The row fits
/// its width by NowPlayingChrome: the gaps give first (to 4), then the keys (never under 44); where even
/// that can't hold them, Back to the current line hides, then Translate — Search and Select always stay
/// (lyricsVisibleKeys / lyricsKeyFit). Where the song can be sung ([SingScope]) the Sing key leads the row, and
/// opens into the vocal level while Sing is on; elsewhere there is no trace of it. Translate
/// stays lit while its translation runs (文 and A change places meanwhile) and ignores taps until it ends.
class LyricsActionBar extends StatelessWidget {
  const LyricsActionBar({
    super.key,
    required this.busy,
    this.translating = false,
    this.canTranslate = false,
    this.onTranslate,
    required this.canSelect,
    required this.canRecenter,
    required this.onSearch,
    required this.onSelect,
    required this.onRecenter,
    this.iconSize = LyricToolsMetrics.keySize,
  });

  final bool busy;
  final bool translating;
  final bool canTranslate;
  final VoidCallback? onTranslate;
  final bool canSelect;
  final bool canRecenter;

  /// Search, with the key's global rect (the surface grows out of the key).
  final void Function(Rect? from) onSearch;
  final VoidCallback onSelect;
  final VoidCallback onRecenter;
  final double iconSize;

  @override
  Widget build(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final sing = SingScope.maybeOf(context)?.ui;
    LyricsKey key(LyricsTool tool) => switch (tool) {
      LyricsTool.search => LyricsKey(
        key: const ValueKey('lyrics-tool-search'),
        icon: YoinSymbols.search,
        label: strings.cdSearchLyrics,
        enabled: !busy,
        onTap: () => onSearch(null),
        onTapFrom: onSearch,
      ),
      LyricsTool.translate => LyricsKey(
        key: const ValueKey('lyrics-tool-translate'),
        icon: YoinSymbols.translate,
        symbol: (color, size) => TranslateSymbol(translating: translating, color: color, size: size),
        label: strings.cdTranslateLyrics,
        enabled: (!busy || translating) && canTranslate,
        onTap: () {
          if (!busy) onTranslate?.call();
        },
      ),
      LyricsTool.recenter => LyricsKey(
        key: const ValueKey('lyrics-tool-recenter'),
        icon: YoinSymbols.recenter,
        label: strings.cdReturnCurrentLine,
        enabled: !busy && canRecenter,
        onTap: onRecenter,
      ),
      LyricsTool.select => LyricsKey(
        key: const ValueKey('lyrics-tool-select'),
        icon: YoinSymbols.check,
        label: canSelect ? strings.cdSelectLyrics : strings.cdAddLyrics,
        enabled: !busy,
        onTap: onSelect,
      ),
    };
    return LayoutBuilder(
      builder: (context, constraints) {
        final shown = NowPlayingChrome.lyricsVisibleKeys(constraints.maxWidth, iconSize, singSupported: sing != null);
        final keys = [for (final tool in shown) key(tool)];
        return sing == null
            ? LyricsKeyRow(size: iconSize, keys: keys)
            : _withSing(sing, keys, constraints.maxWidth);
      },
    );
  }

  /// The Sing key and the keys after it. As it opens they give it their gaps, then their width, on its spring.
  Widget _withSing(SingUi sing, List<LyricsKey> keys, double maxWidth) {
    LyricsKeyFit fitted({required bool open}) => NowPlayingChrome.lyricsKeyFit(
      maxWidth,
      iconSize,
      keyCount: keys.length,
      singSupported: true,
      singExpanded: open,
    );
    final closed = fitted(open: false), opened = fitted(open: true);
    return SingOpening(
      on: sing.on,
      builder: (context, open) {
        final t = open.clamp(0.0, 1.0);
        final fit = LyricsKeyFit(
          keyWidth: lerpDouble(closed.keyWidth, opened.keyWidth, t)!,
          gap: lerpDouble(closed.gap, opened.gap, t)!,
          capsuleMax: opened.capsuleMax,
        );
        final room = maxWidth - (fit.keyWidth + fit.gap) * keys.length;
        return Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            SingKey(
              ui: sing,
              open: open,
              width: math.min(lerpDouble(iconSize, opened.capsuleMax, open)!, math.max(iconSize, room)),
              size: iconSize,
              corner: LyricToolsMetrics.cornerShare,
            ),
            SizedBox(width: fit.gap),
            LyricsKeyRow(size: iconSize, keys: keys, fit: fit),
          ],
        );
      },
    );
  }
}

/// Select mode's keys in the tools' slot (LyricsSelectionBar): leave
/// (emphasized), copy, share as an image, edit the lyrics.
class LyricsSelectionBar extends StatelessWidget {
  const LyricsSelectionBar({
    super.key,
    required this.selectedCount,
    required this.onClose,
    required this.onCopy,
    required this.onShare,
    required this.onEdit,
    this.iconSize = LyricToolsMetrics.keySize,
  });

  final int selectedCount;
  final VoidCallback onClose;
  final VoidCallback onCopy;
  final VoidCallback onShare;
  final VoidCallback onEdit;
  final double iconSize;

  @override
  Widget build(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final picked = selectedCount > 0;
    return LyricsKeyRow(
      size: iconSize,
      keys: [
        LyricsKey(
          key: const ValueKey('lyrics-select-close'),
          icon: YoinSymbols.close,
          label: strings.cdDoneSelecting,
          enabled: true,
          emphasized: true,
          onTap: onClose,
        ),
        LyricsKey(
          key: const ValueKey('lyrics-select-copy'),
          icon: YoinSymbols.copy,
          label: strings.cdCopyLyrics,
          enabled: picked,
          onTap: onCopy,
        ),
        LyricsKey(
          key: const ValueKey('lyrics-select-share'),
          icon: YoinSymbols.share,
          label: strings.cdShareLyricsImage,
          enabled: picked,
          onTap: onShare,
        ),
        LyricsKey(
          key: const ValueKey('lyrics-select-edit'),
          icon: YoinSymbols.edit,
          label: strings.cdEditLyrics,
          enabled: true,
          onTap: onEdit,
        ),
      ],
    );
  }
}

/// One lyric key's look and action.
class LyricsKey {
  const LyricsKey({
    required this.key,
    required this.icon,
    this.symbol,
    required this.label,
    required this.enabled,
    required this.onTap,
    this.onTapFrom,
    this.emphasized = false,
  });

  final Key key;
  final IconData icon;

  /// Drawn instead of [icon]: a symbol that moves while it works.
  final Widget Function(Color color, double size)? symbol;
  final String label;
  final bool enabled;
  final VoidCallback onTap;

  /// Instead of [onTap] when set: the tap with the key's global rect (a surface that grows out of it).
  final void Function(Rect from)? onTapFrom;

  /// The key that leaves a mode reads stronger than the actions beside it.
  final bool emphasized;
}

/// The lyric keys' connected group (LyricsKeyRow): [size]-tall keys 8 apart,
/// the pressed one widening into its neighbours on the standard spatial
/// spring (M3 Expressive ButtonGroup's press, same expanded ratio). Where the
/// row is narrower than its keys the gaps give to 4, then the keys narrow,
/// never under 44 (NowPlayingChrome.lyricsKeyFit).
class LyricsKeyRow extends StatefulWidget {
  const LyricsKeyRow({super.key, required this.keys, this.size = LyricToolsMetrics.keySize, this.fit});

  final List<LyricsKey> keys;
  final double size;

  /// The keys' widths and gap where the row shares its width with Sing; null: this row fits its own.
  final LyricsKeyFit? fit;

  @override
  State<LyricsKeyRow> createState() => _LyricsKeyRowState();
}

class _LyricsKeyRowState extends State<LyricsKeyRow> with TickerProviderStateMixin {
  final List<SpringValue> _press = [];

  SpringValue _pressAt(int i) {
    while (_press.length <= i) {
      _press.add(SpringValue(vsync: this, initial: 0, spring: YoinSprings.standardDefaultSpatial));
    }
    return _press[i];
  }

  void _setPressed(int i, bool pressed) {
    final spring = _pressAt(i);
    if (MediaQuery.disableAnimationsOf(context)) {
      spring.snapTo(pressed ? 1 : 0);
    } else {
      spring.animateTo(pressed ? 1 : 0);
    }
  }

  @override
  void dispose() {
    for (final p in _press) {
      p.dispose();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final keys = widget.keys;
    final springs = [for (var i = 0; i < keys.length; i++) _pressAt(i)];
    if (widget.fit case final fit?) return _row(keys, springs, fit, _total(keys, fit));
    return LayoutBuilder(
      builder: (context, constraints) {
        final fit = NowPlayingChrome.lyricsKeyFit(
          constraints.maxWidth,
          widget.size,
          keyCount: keys.length,
          singSupported: false,
          singExpanded: false,
        );
        return Align(
          alignment: AlignmentDirectional.centerStart,
          widthFactor: 1,
          // The keys' own height, whatever the slot: a row that filled it sat centred there, higher than the
          // one led by Sing, and select mode's keys jumped up from the tools'.
          heightFactor: 1,
          child: _row(keys, springs, fit, _total(keys, fit)),
        );
      },
    );
  }

  static double _total(List<LyricsKey> keys, LyricsKeyFit fit) =>
      fit.keyWidth * keys.length + fit.gap * (keys.length - 1).clamp(0, 99);

  Widget _row(List<LyricsKey> keys, List<SpringValue> springs, LyricsKeyFit fit, double total) => SizedBox(
    height: widget.size,
    width: total,
    child: AnimatedBuilder(
      animation: Listenable.merge([for (final s in springs) s.animation]),
      builder: (context, _) {
        final widths = lyricsKeyWidths(keys.length, fit.keyWidth, (i) => springs[i].value);
        return Row(
          children: [
            for (var i = 0; i < keys.length; i++) ...[
              if (i > 0) SizedBox(width: fit.gap),
              SizedBox(
                width: widths[i],
                height: widget.size,
                child: Listener(
                  onPointerDown: keys[i].enabled ? (_) => _setPressed(i, true) : null,
                  onPointerUp: (_) => _setPressed(i, false),
                  onPointerCancel: (_) => _setPressed(i, false),
                  child: _LyricsKeyButton(spec: keys[i], size: widget.size),
                ),
              ),
            ],
          ],
        );
      },
    ),
  );
}

/// A filled tonal icon key: primaryContainer (primary when emphasized),
/// corner 0.31 of its size; M3's disabled colours when off.
class _LyricsKeyButton extends StatelessWidget {
  const _LyricsKeyButton({required this.spec, required this.size});

  final LyricsKey spec;
  final double size;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final container = !spec.enabled
        ? colors.onSurface.withValues(alpha: 0.1)
        : (spec.emphasized ? colors.primary : colors.primaryContainer);
    final content = !spec.enabled
        ? colors.onSurface.withValues(alpha: 0.38)
        : (spec.emphasized ? colors.onPrimary : colors.onPrimaryContainer);
    return Semantics(
      key: spec.key,
      button: true,
      enabled: spec.enabled,
      label: spec.label,
      excludeSemantics: true,
      child: Material(
        color: container,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(size * LyricToolsMetrics.cornerShare)),
        clipBehavior: Clip.antiAlias,
        child: Builder(
          builder: (context) => InkWell(
            onTap: !spec.enabled
                ? null
                : () {
                    final from = spec.onTapFrom;
                    final box = context.findRenderObject();
                    if (from != null && box is RenderBox && box.hasSize) {
                      from(box.localToGlobal(Offset.zero) & box.size);
                    } else {
                      spec.onTap();
                    }
                  },
            child: Center(child: spec.symbol?.call(content, 24) ?? Icon(spec.icon, color: content, size: 24)),
          ),
        ),
      ),
    );
  }
}

/// Hands [builder] the idle tools' step-away (0 here → 1 away) on the default
/// spatial spring, for a slot that collapses when they idle (the wide
/// layout's right column: the lyrics grow into it).
class LyricToolsAwayBuilder extends StatefulWidget {
  const LyricToolsAwayBuilder({super.key, required this.builder});

  final Widget Function(BuildContext context, double away) builder;

  @override
  State<LyricToolsAwayBuilder> createState() => _LyricToolsAwayBuilderState();
}

class _LyricToolsAwayBuilderState extends State<LyricToolsAwayBuilder> with TickerProviderStateMixin {
  late final SpringValue _away = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
  FocusIdle? _idle;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final next = LyricToolsScope.maybeOf(context)?.idle;
    if (next == _idle) return;
    _idle?.removeListener(_onIdle);
    _idle = next;
    _idle?.addListener(_onIdle);
    _away.snapTo(next?.idle ?? false ? 1 : 0);
  }

  void _onIdle() {
    if (!mounted) return;
    final target = (_idle?.idle ?? false) ? 1.0 : 0.0;
    if (MediaQuery.disableAnimationsOf(context)) {
      _away.snapTo(target);
    } else {
      _away.animateTo(target);
    }
  }

  @override
  void dispose() {
    _idle?.removeListener(_onIdle);
    _away.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _away.animation,
    builder: (context, _) => widget.builder(context, _away.value.clamp(0.0, 1.0)),
  );
}

/// Once the tools are gone ([LyricToolsController.hidden], not while they
/// still fade: a tap on a key that shows is the key's), the first tap in the
/// bottom [band] of this area only wakes them (lyricToolsWakeGuard): the slot
/// they left collapsed and the title or the lyric lines sank into it, so a
/// blind tap aimed at a tool would open the title's album or seek the lyrics.
/// The tap is absorbed at hit test (the player's touch tracker wakes the
/// tools); drags still reach the gestures around it.
class LyricToolsWakeGuard extends StatelessWidget {
  const LyricToolsWakeGuard({super.key, required this.enabled, required this.band, required this.child});

  final bool enabled;
  final double band;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final hidden = LyricToolsScope.maybeOf(context)?.hidden;
    if (!enabled || hidden == null) return child;
    return Stack(
      fit: StackFit.passthrough,
      children: [
        child,
        ValueListenableBuilder<bool>(
          valueListenable: hidden,
          builder: (context, gone, _) => !gone
              ? const SizedBox.shrink()
              : Positioned(
                  left: 0,
                  right: 0,
                  bottom: 0,
                  height: band,
                  child: GestureDetector(
                    key: const ValueKey('lyrics-tools-wake-guard'),
                    behavior: HitTestBehavior.opaque,
                    onTap: () {},
                  ),
                ),
        ),
      ],
    );
  }
}
