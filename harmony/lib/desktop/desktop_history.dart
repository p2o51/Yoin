/// The title row's Back and Forward (Android YoinNavHost desktopForward): Back leaves the page in the stage
/// (the app Navigator's pushed pages, detail pages first); Forward re-opens what Back left. Opening anything
/// new drops the forward list, as a browser does. The Library's full screen is not a place of its own (YOI-93,
/// the Mac's Navigator): showing or leaving it never enters Back / Forward; Back from a page opened from it
/// brings it again.
library;

import 'package:flutter/widgets.dart';

import '../ui/navigation/yoin_push_route.dart';

/// The name every detail page's route carries (DetailRoutes), so Forward can re-open it and the stage
/// knows a detail page is on top.
const String detailRouteName = 'yoin/detail';

/// A detail page Back closed: Forward pushes its builder again.
final class DesktopForwardPage {
  const DesktopForwardPage(this.builder, this.settings);
  final WidgetBuilder builder;
  final RouteSettings settings;
}

/// The window's navigation history for the title row. Also a [NavigatorObserver] on the app Navigator
/// (main.dart), so it hears every push and pop: the title row's keys and the shell's back entries follow.
class DesktopHistory extends NavigatorObserver with ChangeNotifier {
  DesktopHistory._();

  /// One per app (the app has one Navigator).
  static final DesktopHistory instance = DesktopHistory._();

  final List<DesktopForwardPage> _forward = [];
  final List<Route<dynamic>> _stack = [];

  /// The detail page the title row's Back asked to leave: it joins [_forward] once it has really gone.
  Route<dynamic>? _leaving;

  /// The title row's Back is being dispatched: the page answers it, Focus and the panel stay as they are
  /// (Android's desktopBack).
  bool get goingBack => _goingBack;
  bool _goingBack = false;

  /// A push made by Forward itself (it must not clear the forward list).
  bool _replaying = false;

  /// Pages pushed over the shell (the app Navigator's routes above the first).
  int get pageDepth => _stack.length <= 1 ? 0 : _stack.length - 1;

  /// The pages over the shell without the sheets, dialogs and pickers above them: a sheet opened over the
  /// full-screen Library (the Inbox's add sheet, Paste, a song's sheet) must not bring the panel back behind it.
  int get stageDepth => _stack.skip(1).where((route) => route is! PopupRoute).length;

  /// A sheet, dialog or picker is on top of the pages.
  bool get sheetOnTop => _stack.isNotEmpty && _stack.last is PopupRoute;

  /// The route on top.
  Route<dynamic>? get top => _stack.lastOrNull;

  /// A page was opened over [route], a sheet or dialog.
  bool coveredByPage(Route<dynamic> route) =>
      _stack.skip(_stack.indexOf(route) + 1).any((over) => over is! PopupRoute);

  /// The top route is a detail page (album, artist, playlist).
  bool get detailOnTop => _stack.isNotEmpty && _stack.last.settings.name == detailRouteName;

  /// The id of the detail page on top (the rail marks its cover), null when none.
  Object? get detailOnTopId => detailOnTop ? _stack.last.settings.arguments : null;

  bool get canGoBack => pageDepth > 0;
  bool get canGoForward => _forward.isNotEmpty;

  /// For tests: back to a fresh window.
  @visibleForTesting
  void reset() {
    _forward.clear();
    _stack.clear();
    _leaving = null;
    _goingBack = false;
    _replaying = false;
  }

  /// Back: the page on top. A page that keeps the back for a state of its own stays, and Forward gains nothing.
  Future<void> back(NavigatorState navigator) async {
    if (!navigator.canPop()) return;
    _leaving = _stack.isNotEmpty ? _stack.last : null;
    _goingBack = true;
    try {
      await navigator.maybePop();
    } finally {
      _goingBack = false;
    }
  }

  /// Forward: re-opens what Back left last.
  void forward(NavigatorState navigator) {
    if (_forward.isEmpty) return;
    final step = _forward.removeLast();
    _replay(() => navigator.push(YoinPushRoute<void>(builder: step.builder, settings: step.settings)));
    notifyListeners();
  }

  /// The pages Back left are another account's now: Forward has nowhere to go.
  void forgetForward() {
    if (_forward.isEmpty) return;
    _forward.clear();
    _changed();
  }

  void _replay(VoidCallback action) {
    _replaying = true;
    try {
      action();
    } finally {
      _replaying = false;
    }
  }

  @override
  void didPush(Route<dynamic> route, Route<dynamic>? previousRoute) {
    _stack.add(route);
    _leaving = null;
    // A page route opened by anything but Forward starts a new path (menus and sheets don't).
    if (!_replaying && route is PageRoute && _stack.length > 1) _forward.clear();
    _changed();
  }

  @override
  void didPop(Route<dynamic> route, Route<dynamic>? previousRoute) {
    _stack.remove(route);
    if (identical(route, _leaving) && route is YoinPushRoute && route.settings.name == detailRouteName) {
      _forward.add(DesktopForwardPage(route.builder, route.settings));
    }
    _leaving = null;
    _changed();
  }

  @override
  void didRemove(Route<dynamic> route, Route<dynamic>? previousRoute) {
    _stack.remove(route);
    _changed();
  }

  @override
  void didReplace({Route<dynamic>? newRoute, Route<dynamic>? oldRoute}) {
    final i = oldRoute == null ? -1 : _stack.indexOf(oldRoute);
    if (newRoute != null) {
      if (i >= 0) {
        _stack[i] = newRoute;
      } else {
        _stack.add(newRoute);
      }
    } else if (i >= 0) {
      _stack.removeAt(i);
    }
    _changed();
  }

  /// Observer calls arrive mid-navigation (possibly mid-build): listeners hear after the frame.
  bool _scheduled = false;

  void _changed() {
    if (_scheduled) return;
    _scheduled = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _scheduled = false;
      notifyListeners();
    });
    WidgetsBinding.instance.ensureVisualUpdate();
  }
}
