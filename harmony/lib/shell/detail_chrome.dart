import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../desktop/desktop_layout.dart' show DesktopShellScope;
import '../desktop/desktop_page_actions.dart';
import '../theme/tokens.dart';

/// One page row in the Play split's ▾ menu (Android DetailMenu rows and the
/// promotable BarExtraActions, which phones show as menu rows).
@immutable
final class DetailMenuAction {
  const DetailMenuAction({
    required this.icon,
    required this.label,
    required this.onTap,
    this.enabled = true,
    this.promotable = false,
    this.onLongPress,
    this.longPressLabel,
  });

  final IconData icon;
  final String label;

  /// Runs after the menu has closed.
  final VoidCallback onTap;

  /// False for a row that only says how things stand (an album being saved, or in the library).
  final bool enabled;

  /// Android's BarExtraAction (Go to artist, Share): where the bar has room —
  /// the centred bar's detail pose — it leaves ▾ for a round button beside
  /// Shuffle; everywhere else it stays a menu row.
  final bool promotable;

  /// A hold on the promoted round button does something else (Share's Share
  /// elsewhere, BarExtraAction.onLongClick); screen readers hear [longPressLabel].
  /// A menu row has no hold, as on Android.
  final VoidCallback? onLongPress;
  final String? longPressLabel;
}

/// What a detail page puts in the window's one bar (its "detail pose":
/// the Play split button + the now-playing pill; adaptive-principles §2).
@immutable
final class DetailPlayActions {
  const DetailPlayActions({
    required this.onPlay,
    this.onShuffle,
    this.menuItems = const [],
    this.playContainer,
    this.playContent,
  });

  final VoidCallback onPlay;
  final VoidCallback? onShuffle;

  /// The ▾ menu's rows after Shuffle play, in order (Android: Play next, Add
  /// to queue, …, then the page's promotable actions such as Go to artist).
  final List<DetailMenuAction> menuItems;

  /// The page's accent for the Play button (cover colour), null = theme primary.
  final Color? playContainer;
  final Color? playContent;
}

/// Detail pages currently mounted, newest last; the bar shows the last one's
/// actions. Pages register through [DetailChromeRegistration].
class DetailChrome extends Notifier<List<(Object, DetailPlayActions)>> {
  @override
  List<(Object, DetailPlayActions)> build() => const [];

  void put(Object token, DetailPlayActions actions) {
    final i = state.indexWhere((e) => identical(e.$1, token));
    state = i < 0 ? [...state, (token, actions)] : ([...state]..[i] = (token, actions));
  }

  void remove(Object token) {
    // A page disposed with the whole ProviderScope (app teardown) removes
    // itself after the notifier is gone: nothing left to remove.
    if (!ref.mounted) return;
    state = [
      for (final e in state)
        if (!identical(e.$1, token)) e,
    ];
  }
}

final detailChromeProvider = NotifierProvider<DetailChrome, List<(Object, DetailPlayActions)>>(DetailChrome.new);

/// The actions the bar should show now, or null on the shell (nav pose).
final topDetailActionsProvider = Provider<DetailPlayActions?>((ref) => ref.watch(detailChromeProvider).lastOrNull?.$2);

/// Wrap a detail page's body: registers [actions] while mounted (null =
/// still loading, nothing to play yet) and removes them when the page goes.
class DetailChromeRegistration extends ConsumerStatefulWidget {
  const DetailChromeRegistration({super.key, required this.actions, required this.child});

  final DetailPlayActions? actions;
  final Widget child;

  @override
  ConsumerState<DetailChromeRegistration> createState() => _DetailChromeRegistrationState();
}

class _DetailChromeRegistrationState extends ConsumerState<DetailChromeRegistration> {
  final Object _token = Object();
  late final DetailChrome _chrome = ref.read(detailChromeProvider.notifier);

  @override
  void initState() {
    super.initState();
    _sync();
  }

  @override
  void didUpdateWidget(DetailChromeRegistration oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.actions != widget.actions) _sync();
  }

  void _sync() {
    final actions = widget.actions;
    // Provider writes can't happen during build; defer to after this frame.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      if (actions == null) {
        _chrome.remove(_token);
      } else {
        _chrome.put(_token, actions);
      }
    });
  }

  @override
  void dispose() {
    final chrome = _chrome;
    final token = _token;
    WidgetsBinding.instance.addPostFrameCallback((_) => chrome.remove(token));
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    // The desktop shell has no bar to pose: the page wears its own Play and Shuffle. One tree either way, so the page
    // keeps its state as the window crosses into that shell and back.
    final desktop = DesktopShellScope.of(context);
    return Stack(
      fit: StackFit.passthrough,
      children: [
        widget.child,
        if (widget.actions case final actions? when desktop)
          PositionedDirectional(
            top: DesktopShellTokens.pageActionsTop,
            end: DesktopShellTokens.pageActionsEnd,
            child: DesktopPagePlayActions(actions: actions),
          ),
      ],
    );
  }
}
