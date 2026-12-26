import 'package:flutter/material.dart';

/// The desktop shell's own Navigator for what the player opens over the window: the lyrics search, the lyrics
/// editor and the share sheet. The app Navigator is only the stage, which full-window Focus covers, and the panel
/// and Focus sit beside it — so these have a layer of their own over both. The snackbar (its "Switch") and the
/// desktop menu are above it still, in the window's own stack.
///
/// Empty, the layer isn't there: it takes no press, says nothing and holds no focus. With a sheet up it is modal
/// (the sheet's barrier, its focus scope), and the keyboard goes back where it was once the last one has gone.
class DesktopPlayerSheetsController extends NavigatorObserver with ChangeNotifier {
  final FocusNode _gate = FocusNode(
    debugLabel: 'desktop player sheets',
    canRequestFocus: false,
    skipTraversal: true,
    descendantsAreFocusable: false,
  );
  final List<Route<dynamic>> _open = [];
  FocusNode? _before;
  bool _disposed = false;

  /// A sheet is up.
  bool get isOpen => _open.isNotEmpty;

  /// The route on top, while one is up.
  Route<dynamic>? get top => _open.lastOrNull;

  /// Under this layer's Navigator (null before it is laid out).
  BuildContext? get sheetContext => navigator?.context;

  /// Esc / system back: the sheet on top, alone. True when there was one.
  bool close() {
    if (!isOpen) return false;
    navigator?.maybePop();
    return true;
  }

  /// Another page of the window was asked for: every sheet goes.
  void closeAll() {
    if (isOpen) navigator?.popUntil((route) => route.isFirst);
  }

  @override
  void didPush(Route<dynamic> route, Route<dynamic>? previousRoute) {
    // The empty page itself.
    if (previousRoute == null) return;
    if (_open.isEmpty) {
      _before = FocusManager.instance.primaryFocus;
      // At once, not with the next frame: the sheet asks for the focus as it is pushed.
      _gate.descendantsAreFocusable = true;
    }
    _open.add(route);
    notifyListeners();
  }

  @override
  void didPop(Route<dynamic> route, Route<dynamic>? previousRoute) => _gone(route);

  @override
  void didRemove(Route<dynamic> route, Route<dynamic>? previousRoute) => _gone(route);

  void _gone(Route<dynamic> route) {
    if (!_open.remove(route) || _disposed) return;
    if (_open.isEmpty) {
      final before = _before;
      _before = null;
      _gate.descendantsAreFocusable = false;
      if (before != null && (before.context?.mounted ?? false) && before.canRequestFocus) before.requestFocus();
    }
    notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    _gate.dispose();
    super.dispose();
  }
}

/// The layer itself, over the whole window. [topInset]: the status bar or the window's caption strip, which the
/// lyrics search keeps clear of.
class DesktopPlayerSheets extends StatelessWidget {
  const DesktopPlayerSheets({super.key, required this.controller, this.topInset = 0});

  final DesktopPlayerSheetsController controller;
  final double topInset;

  @override
  Widget build(BuildContext context) {
    final media = MediaQuery.of(context);
    return MediaQuery(
      data: media.copyWith(
        padding: media.padding.copyWith(top: topInset),
        viewPadding: media.viewPadding.copyWith(top: topInset),
      ),
      child: ListenableBuilder(
        listenable: controller,
        builder: (context, child) => IgnorePointer(
          ignoring: !controller.isOpen,
          child: ExcludeSemantics(excluding: !controller.isOpen, child: child),
        ),
        child: Focus.withExternalFocusNode(
          focusNode: controller._gate,
          includeSemantics: false,
          // MaterialApp's HeroController belongs to the app Navigator.
          child: HeroControllerScope.none(
            child: Navigator(
              observers: [controller],
              onGenerateRoute: (settings) => PageRouteBuilder<void>(
                settings: settings,
                opaque: false,
                requestFocus: false,
                transitionDuration: Duration.zero,
                reverseTransitionDuration: Duration.zero,
                pageBuilder: (_, _, _) => const SizedBox.shrink(),
              ),
            ),
          ),
        ),
      ),
    );
  }
}
