/// The desktop shell's context menu (YOI-93; desktopApp shell/ContextMenu.kt PopMenu, the popup spec's
/// Menu): a right click (or the menu key) on a song, a row or a cover opens a compact menu at the pointer
/// — a head with the cover and title, then groups of 32-tall rows — instead of the phone's long-press
/// sheet. ↑ ↓ (wrapping), Home / End, a letter jumps, ↩ / Space choose, Esc or a press outside closes it.
/// Touch keeps the sheet: only a press with the secondary button (or the keyboard's menu key) asks for
/// the menu, and only in the desktop shell.
///
/// The menus already built for the sheet decide where they open: [desktopContextMenuAnchor] says whether
/// this opening is a desktop shell right click (and where); the sheet's own content then renders its
/// actions as a [DesktopMenu] through [showDesktopContextMenu].
library;

import 'dart:async';

import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../data/model/model.dart';
import '../../desktop/desktop_layout.dart' show DesktopShellScope;
import '../../theme/tokens.dart';
import 'cover_art.dart';

/// Where the menu about to open was asked for: the pointer of the last secondary-button press (a right
/// click, a two-finger click), or the focused target of the keyboard's menu key ([markKeyboard]). Taken
/// once ([take]); any other press forgets it, so a touch long-press never finds it.
abstract final class ContextMenuOrigin {
  static bool _installed = false;
  static Offset? _point;
  static int _atMs = 0;
  static final Stopwatch _clock = Stopwatch()..start();

  /// An origin older than this is stale (a right click on something without a menu).
  static const int freshMs = 2000;

  /// Watches every pointer press (idempotent; the desktop shell installs it).
  static void ensureInstalled() {
    if (_installed) return;
    _installed = true;
    GestureBinding.instance.pointerRouter.addGlobalRoute(_route);
  }

  static void _route(PointerEvent event) {
    if (event is! PointerDownEvent) return;
    if (event.buttons & kSecondaryButton != 0) {
      _point = event.position;
      _atMs = _clock.elapsedMilliseconds;
    } else {
      _point = null;
    }
  }

  /// The keyboard's menu key (Shift+F10, the Menu key) on a target at [point] (global).
  static void markKeyboard(Offset point) {
    _point = point;
    _atMs = _clock.elapsedMilliseconds;
  }

  /// The pending origin (global), once.
  static Offset? take() {
    final point = _point;
    _point = null;
    if (point == null || _clock.elapsedMilliseconds - _atMs > freshMs) return null;
    return point;
  }

  @visibleForTesting
  static void reset() => _point = null;
}

/// Where a menu opening from [context] goes in the desktop shell: the right click's pointer (global), or
/// null — not the desktop shell, or not a right click (a touch long-press keeps its sheet).
Offset? desktopContextMenuAnchor(BuildContext context) {
  final point = ContextMenuOrigin.take();
  if (point == null || !DesktopShellScope.read(context)) return null;
  return point;
}

/// The menu's head: the cover (round for an artist), the title and a quiet line.
@immutable
final class DesktopMenuHeader {
  const DesktopMenuHeader({required this.title, this.subtitle, this.cover, this.round = false, this.fallbackIcon, this.letterName});

  final String title;
  final String? subtitle;
  final CoverRef? cover;
  final bool round;

  /// Drawn where there is no cover.
  final IconData? fallbackIcon;

  /// A playlist's name: its letter cover stands in for missing artwork ([CoverArt.letterName]).
  final String? letterName;
}

/// One row: a symbol, the label; [destructive] rows (alone in the last group) take the error colour,
/// [checked] shows a check at the end (a toggle that is on).
@immutable
final class DesktopMenuAction {
  const DesktopMenuAction({
    required this.label,
    required this.onTap,
    this.icon,
    this.destructive = false,
    this.checked = false,
  });

  final String label;
  final IconData? icon;
  final VoidCallback onTap;
  final bool destructive;
  final bool checked;
}

/// What a menu's content reaches: [close] it.
class DesktopContextMenuScope extends InheritedWidget {
  const DesktopContextMenuScope({super.key, required this.close, required super.child});

  /// Closes the menu (the keyboard focus goes back where it was).
  final VoidCallback close;

  static DesktopContextMenuScope? maybeOf(BuildContext context) =>
      context.getInheritedWidgetOfExactType<DesktopContextMenuScope>();

  @override
  bool updateShouldNotify(DesktopContextMenuScope oldWidget) => false;
}

/// Opens a menu at [position] (global, the pointer) over the whole window: [builder]'s content (a
/// [DesktopMenu], or a widget that builds one from live state). Completes once it has closed.
Future<void> showDesktopContextMenu(BuildContext context, {required Offset position, required WidgetBuilder builder}) {
  final overlay = Overlay.of(context, rootOverlay: true);
  final box = overlay.context.findRenderObject() as RenderBox?;
  final local = box == null || !box.hasSize ? position : box.globalToLocal(position);
  final done = Completer<void>();
  final previousFocus = FocusManager.instance.primaryFocus;
  late final OverlayEntry entry;
  entry = OverlayEntry(
    builder: (_) => _DesktopMenuLayer(
      position: local,
      builder: builder,
      onClosing: () {
        // The focus goes back to what had it (a row, the shortcuts' anchor) before the chosen action runs,
        // so a page the action pushes keeps the focus it takes.
        final previous = previousFocus;
        if (previous != null && previous.context != null && previous.context!.mounted && previous.canRequestFocus) {
          previous.requestFocus();
        }
      },
      onClosed: () {
        entry.remove();
        entry.dispose();
        if (!done.isCompleted) done.complete();
      },
    ),
  );
  overlay.insert(entry);
  return done.future;
}

class _DesktopMenuLayer extends StatefulWidget {
  const _DesktopMenuLayer({
    required this.position,
    required this.builder,
    required this.onClosing,
    required this.onClosed,
  });

  final Offset position;
  final WidgetBuilder builder;
  final VoidCallback onClosing;
  final VoidCallback onClosed;

  @override
  State<_DesktopMenuLayer> createState() => _DesktopMenuLayerState();
}

class _DesktopMenuLayerState extends State<_DesktopMenuLayer> with SingleTickerProviderStateMixin {
  late final AnimationController _motion = AnimationController(
    vsync: this,
    duration: DesktopMenuTokens.open,
    reverseDuration: DesktopMenuTokens.close,
  );
  late final CurvedAnimation _curved = CurvedAnimation(
    parent: _motion,
    curve: Curves.easeOutCubic,
    reverseCurve: Curves.easeInCubic,
  );
  late final Animation<double> _scale = Tween<double>(begin: DesktopMenuTokens.scaleFrom, end: 1).animate(_curved);
  final FocusScopeNode _scope = FocusScopeNode(debugLabel: 'desktop context menu');
  bool _closing = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      if (MediaQuery.maybeDisableAnimationsOf(context) ?? false) {
        _motion.value = 1;
      } else {
        _motion.forward();
      }
    });
  }

  @override
  void dispose() {
    _curved.dispose();
    _motion.dispose();
    _scope.dispose();
    super.dispose();
  }

  void _close() {
    if (_closing) return;
    widget.onClosing();
    if (!mounted) return;
    setState(() => _closing = true);
    if (MediaQuery.maybeDisableAnimationsOf(context) ?? false) {
      widget.onClosed();
      return;
    }
    _motion.reverse().whenCompleteOrCancel(widget.onClosed);
  }

  KeyEventResult _onKey(FocusNode node, KeyEvent event) {
    if (event is KeyUpEvent) return KeyEventResult.ignored;
    if (event.logicalKey == LogicalKeyboardKey.escape) {
      _close();
      return KeyEventResult.handled;
    }
    // Modal: the window's shortcuts wait while the menu is up.
    return KeyEventResult.handled;
  }

  @override
  Widget build(BuildContext context) {
    return DesktopContextMenuScope(
      close: _close,
      child: FocusScope(
        node: _scope,
        autofocus: true,
        onKeyEvent: _onKey,
        child: LayoutBuilder(
          builder: (context, constraints) {
            final size = constraints.biggest;
            final flipX = widget.position.dx + DesktopMenuTokens.width > size.width - DesktopMenuTokens.margin;
            return Stack(
              fit: StackFit.expand,
              children: [
                // A press anywhere outside closes the menu (and is spent on it).
                Listener(
                  key: const ValueKey('desktop-menu-outside'),
                  behavior: HitTestBehavior.opaque,
                  onPointerDown: (_) => _close(),
                  child: const SizedBox.expand(),
                ),
                CustomSingleChildLayout(
                  delegate: _MenuPlacement(widget.position),
                  child: IgnorePointer(
                    ignoring: _closing,
                    child: FadeTransition(
                      opacity: _curved,
                      child: ScaleTransition(
                        scale: _scale,
                        alignment: flipX ? Alignment.topRight : Alignment.topLeft,
                        child: Builder(builder: widget.builder),
                      ),
                    ),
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

/// At the pointer, the menu's top-left corner; past the window's end or bottom edge it flips to the
/// pointer's other side, then stays [DesktopMenuTokens.margin] inside the window.
class _MenuPlacement extends SingleChildLayoutDelegate {
  const _MenuPlacement(this.position);

  final Offset position;

  @override
  BoxConstraints getConstraintsForChild(BoxConstraints constraints) => BoxConstraints(
    maxWidth: DesktopMenuTokens.width,
    minWidth: DesktopMenuTokens.width,
    maxHeight: (constraints.maxHeight - 2 * DesktopMenuTokens.margin).clamp(0, double.infinity),
  );

  @override
  Offset getPositionForChild(Size size, Size child) {
    const m = DesktopMenuTokens.margin;
    var x = position.dx;
    var y = position.dy;
    if (x + child.width > size.width - m) x = position.dx - child.width;
    if (y + child.height > size.height - m) y = position.dy - child.height;
    x = x.clamp(m, (size.width - child.width - m).clamp(m, double.infinity));
    y = y.clamp(m, (size.height - child.height - m).clamp(m, double.infinity));
    return Offset(x, y);
  }

  @override
  bool shouldRelayout(_MenuPlacement oldDelegate) => oldDelegate.position != position;
}

/// The menu itself: the surface, the [header], then each non-empty group of rows with a hairline between.
/// One highlight that the pointer and the keys share. Choosing a row closes the menu, then runs it.
class DesktopMenu extends StatefulWidget {
  const DesktopMenu({super.key, required this.groups, this.header, this.semanticLabel});

  final DesktopMenuHeader? header;
  final List<List<DesktopMenuAction>> groups;

  /// What screen readers call the menu (default: the head's title).
  final String? semanticLabel;

  @override
  State<DesktopMenu> createState() => _DesktopMenuState();
}

class _DesktopMenuState extends State<DesktopMenu> {
  /// Holds the keys for the whole menu; its own highlight shows where they are, so it takes no focus ring.
  final FocusNode _keys = FocusNode(debugLabel: 'desktop menu keys', skipTraversal: true);
  int _highlight = -1;

  List<DesktopMenuAction> get _actions => [for (final g in widget.groups) ...g];

  @override
  void dispose() {
    _keys.dispose();
    super.dispose();
  }

  void _choose(DesktopMenuAction action) {
    final scope = DesktopContextMenuScope.maybeOf(context);
    scope?.close();
    action.onTap();
  }

  KeyEventResult _onKey(FocusNode node, KeyEvent event) {
    if (event is KeyUpEvent) return KeyEventResult.ignored;
    final actions = _actions;
    final n = actions.length;
    if (n == 0) return KeyEventResult.ignored;
    final key = event.logicalKey;
    int? next;
    if (key == LogicalKeyboardKey.arrowDown) {
      next = _highlight < 0 ? 0 : (_highlight + 1) % n;
    } else if (key == LogicalKeyboardKey.arrowUp) {
      next = _highlight < 0 ? n - 1 : (_highlight - 1 + n) % n;
    } else if (key == LogicalKeyboardKey.home) {
      next = 0;
    } else if (key == LogicalKeyboardKey.end) {
      next = n - 1;
    } else if (key == LogicalKeyboardKey.enter ||
        key == LogicalKeyboardKey.numpadEnter ||
        key == LogicalKeyboardKey.space) {
      if (_highlight >= 0 && _highlight < n) _choose(actions[_highlight]);
      return KeyEventResult.handled;
    } else if (event.character case final ch? when ch.trim().length == 1) {
      // A letter jumps to the next row starting with it.
      final lower = ch.toLowerCase();
      bool match(int j) => actions[j].label.toLowerCase().startsWith(lower);
      for (var k = 1; k <= n; k++) {
        final j = (_highlight + k) % n;
        if (j >= 0 && match(j)) {
          next = j;
          break;
        }
      }
      if (next == null) return KeyEventResult.handled;
    } else {
      return KeyEventResult.ignored;
    }
    setState(() => _highlight = next!);
    return KeyEventResult.handled;
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final dark = theme.brightness == Brightness.dark;
    final header = widget.header;
    final groups = [
      for (final g in widget.groups)
        if (g.isNotEmpty) g,
    ];
    var index = 0;
    final children = <Widget>[
      if (header != null) _Head(header: header),
      for (final (gi, group) in groups.indexed) ...[
        if (gi > 0 || header != null) const _Hairline(),
        for (final action in group) _row(action, index++),
      ],
    ];
    final shape = RoundedSuperellipseBorder(
      borderRadius: BorderRadius.circular(DesktopMenuTokens.corner),
      side: BorderSide(color: colors.outlineVariant.withValues(alpha: DesktopMenuTokens.hairlineAlpha)),
    );
    return Semantics(
      scopesRoute: true,
      namesRoute: true,
      explicitChildNodes: true,
      label: widget.semanticLabel ?? header?.title,
      child: Focus(
        focusNode: _keys,
        autofocus: true,
        onKeyEvent: _onKey,
        child: Material(
          key: const ValueKey('desktop-context-menu'),
          type: MaterialType.card,
          color: dark ? colors.surfaceContainerHigh : colors.surfaceContainer,
          shape: shape,
          elevation: DesktopMenuTokens.elevation,
          shadowColor: dark ? Colors.black : colors.shadow.withValues(alpha: 0.5),
          clipBehavior: Clip.antiAlias,
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(DesktopMenuTokens.padding),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: children,
            ),
          ),
        ),
      ),
    );
  }

  Widget _row(DesktopMenuAction action, int i) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final lit = _highlight == i;
    final background = switch ((lit, action.destructive)) {
      (true, true) => colors.errorContainer,
      (true, false) => colors.secondaryContainer,
      _ => Colors.transparent,
    };
    final ink = switch ((lit, action.destructive)) {
      (true, true) => colors.onErrorContainer,
      (false, true) => colors.error,
      (true, false) => colors.onSecondaryContainer,
      _ => colors.onSurface,
    };
    final quiet = switch ((lit, action.destructive)) {
      (true, true) => colors.onErrorContainer,
      (false, true) => colors.error,
      (true, false) => colors.onSecondaryContainer,
      _ => colors.onSurfaceVariant,
    };
    return Semantics(
      button: true,
      selected: action.checked ? true : null,
      label: action.label,
      excludeSemantics: true,
      onTap: () => _choose(action),
      child: MouseRegion(
        cursor: SystemMouseCursors.click,
        onEnter: (_) => setState(() => _highlight = i),
        onHover: (_) {
          if (_highlight != i) setState(() => _highlight = i);
        },
        child: GestureDetector(
          key: ValueKey('desktop-menu-row-${action.label}'),
          behavior: HitTestBehavior.opaque,
          onTap: () => _choose(action),
          child: Container(
            height: DesktopMenuTokens.rowHeight,
            padding: const EdgeInsets.symmetric(horizontal: DesktopMenuTokens.rowPaddingH),
            decoration: BoxDecoration(
              color: background,
              borderRadius: BorderRadius.circular(DesktopMenuTokens.rowCorner),
            ),
            child: Row(
              children: [
                SizedBox.square(
                  dimension: DesktopMenuTokens.icon,
                  child: action.icon == null ? null : Icon(action.icon, size: DesktopMenuTokens.icon, color: quiet),
                ),
                const SizedBox(width: DesktopMenuTokens.iconGap),
                Expanded(
                  child: Text(
                    action.label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.bodyMedium!.copyWith(color: ink),
                  ),
                ),
                if (action.checked) Icon(YoinSymbols.check, size: DesktopMenuTokens.icon, color: quiet),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _Head extends StatelessWidget {
  const _Head({required this.header});

  final DesktopMenuHeader header;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final subtitle = header.subtitle?.trim();
    const size = DesktopMenuTokens.headCover;
    final radius = header.round ? size / 2 : ShapeTokens.thumb;
    final hasArt = header.cover != null || header.fallbackIcon != null || header.letterName != null;
    return Padding(
      padding: const EdgeInsets.fromLTRB(8, 6, 8, 8),
      child: Row(
        children: [
          if (hasArt) ...[
            header.cover == null && header.letterName == null
                ? Container(
                    width: size,
                    height: size,
                    decoration: BoxDecoration(
                      color: colors.surfaceContainerHighest,
                      borderRadius: BorderRadius.circular(radius),
                    ),
                    child: Icon(header.fallbackIcon, size: 20, color: colors.onSurfaceVariant),
                  )
                : CoverArt(cover: header.cover, size: size, radius: radius, letterName: header.letterName),
            const SizedBox(width: DesktopMenuTokens.headGap),
          ],
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: [
                Text(
                  header.title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: theme.textTheme.titleSmall!.copyWith(fontWeight: FontWeight.w600, color: colors.onSurface),
                ),
                if (subtitle != null && subtitle.isNotEmpty)
                  Text(
                    subtitle,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.bodySmall!.copyWith(color: colors.onSurfaceVariant),
                  ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _Hairline extends StatelessWidget {
  const _Hairline();

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.symmetric(
      horizontal: DesktopMenuTokens.dividerInsetH,
      vertical: DesktopMenuTokens.dividerInsetV,
    ),
    child: Container(
      height: 1,
      color: Theme.of(context).colorScheme.outlineVariant.withValues(alpha: DesktopMenuTokens.dividerAlpha),
    ),
  );
}
