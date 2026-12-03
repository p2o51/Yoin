/// The title row's Back and Forward (Android YoinNavHost desktopSectionBack / desktopForward): Back
/// leaves the page in the stage (the app Navigator's pushed pages, detail pages first), then steps back
/// through the Home ⇄ Library switches; Forward re-opens what Back left. Opening anything new drops the
/// forward list, as a browser does.
library;

import 'package:flutter/widgets.dart';

import '../shell/yoin_section.dart';
import '../ui/navigation/yoin_push_route.dart';

/// The name every detail page's route carries (DetailRoutes), so Forward can re-open it and the stage
/// knows a detail page is on top.
const String detailRouteName = 'yoin/detail';

/// One step Forward can take.
sealed class DesktopForwardStep {
  const DesktopForwardStep();
}

/// A detail page Back closed: Forward pushes its builder again.
final class DesktopForwardPage extends DesktopForwardStep {
  const DesktopForwardPage(this.builder, this.settings);
  final WidgetBuilder builder;
  final RouteSettings settings;
}

/// A section Back left: Forward selects it again.
final class DesktopForwardSection extends DesktopForwardStep {
  const DesktopForwardSection(this.section);
  final YoinSection section;
}

/// The window's navigation history for the title row. Also a [NavigatorObserver] on the app Navigator
/// (main.dart), so it hears every push and pop: the title row's keys and the shell's back entries follow.
class DesktopHistory extends NavigatorObserver with ChangeNotifier {
  DesktopHistory._();

  /// One per app (the app has one Navigator).
  static final DesktopHistory instance = DesktopHistory._();

  final List<YoinSection> _sectionBack = [];
  final List<DesktopForwardStep> _forward = [];
  final List<Route<dynamic>> _stack = [];

  /// A push or section change made by Forward itself (it must not clear the forward list).
  bool _replaying = false;

  /// The section the shell showed last (to note where a switch came from).
  YoinSection? _section;

  /// Pages pushed over the shell (the app Navigator's routes above the first).
  int get pageDepth => _stack.length <= 1 ? 0 : _stack.length - 1;

  /// The top route is a detail page (album, artist, playlist).
  bool get detailOnTop => _stack.isNotEmpty && _stack.last.settings.name == detailRouteName;

  /// The id of the detail page on top (the rail marks its cover), null when none.
  Object? get detailOnTopId => detailOnTop ? _stack.last.settings.arguments : null;

  bool get canGoBack => pageDepth > 0 || _sectionBack.isNotEmpty;
  bool get canGoForward => _forward.isNotEmpty;

  /// For tests: back to a fresh window.
  @visibleForTesting
  void reset() {
    _sectionBack.clear();
    _forward.clear();
    _stack.clear();
    _section = null;
    _replaying = false;
  }

  /// The shell's section is [section] now (the shell calls this on every change).
  void sectionShown(YoinSection section) {
    final previous = _section;
    _section = section;
    if (previous == null || previous == section) return;
    if (!_replaying) {
      _sectionBack.add(previous);
      _forward.clear();
    }
    notifyListeners();
  }

  /// Back: the page on top, else the last section switch. [selectSection] switches the shell.
  void back(NavigatorState navigator, ValueChanged<YoinSection> selectSection) {
    if (navigator.canPop()) {
      final top = _stack.isNotEmpty ? _stack.last : null;
      if (top is YoinPushRoute && top.settings.name == detailRouteName) {
        _forward.add(DesktopForwardPage(top.builder, top.settings));
      }
      navigator.maybePop();
      notifyListeners();
      return;
    }
    if (_sectionBack.isEmpty) return;
    final to = _sectionBack.removeLast();
    final from = _section;
    if (from != null) _forward.add(DesktopForwardSection(from));
    _replay(() => selectSection(to));
    notifyListeners();
  }

  /// Forward: re-opens what Back left last.
  void forward(NavigatorState navigator, ValueChanged<YoinSection> selectSection) {
    if (_forward.isEmpty) return;
    final step = _forward.removeLast();
    switch (step) {
      case DesktopForwardPage(:final builder, :final settings):
        _replay(() => navigator.push(YoinPushRoute<void>(builder: builder, settings: settings)));
      case DesktopForwardSection(:final section):
        final from = _section;
        if (from != null && from != section) _sectionBack.add(from);
        _replay(() => selectSection(section));
    }
    notifyListeners();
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
    // A page route opened by anything but Forward starts a new path (menus and sheets don't).
    if (!_replaying && route is PageRoute && _stack.length > 1) _forward.clear();
    _changed();
  }

  @override
  void didPop(Route<dynamic> route, Route<dynamic>? previousRoute) {
    _stack.remove(route);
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
