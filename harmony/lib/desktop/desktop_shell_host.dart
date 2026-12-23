import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../app/providers.dart' show keyValueStoreProvider;
import '../data/model/model.dart';
import '../detail/detail_routes.dart';
import '../home/home_account_switcher.dart';
import '../home/home_actions.dart';
import '../home/home_bubble_tips.dart' show HomeBubbleTip;
import '../home/home_edit.dart';
import '../home/home_header.dart';
import '../home/home_section.dart';
import '../home/home_strings.dart';
import '../home/home_ui_state.dart';
import '../home/home_view_model.dart';
import '../library/add_to_playlist_flow.dart';
import '../library/library_view_model.dart' show libraryViewModelProvider, LibraryContent;
import '../library/library_search.dart' show librarySearchProvider;
import '../library/library_search_view.dart' show DesktopLibrarySearchRoute, openDesktopLibrarySearch;
import '../memories/ledger/memory_ledger_strings.dart';
import '../memories/memories_reveal_scope.dart';
import '../nowplaying/devices/devices_sheet.dart';
import '../nowplaying/note_logic.dart';
import '../nowplaying/now_playing_view_model.dart';
import '../nowplaying/nowplaying_strings.dart';
import '../nowplaying/overlay_controller.dart' show NowPlayingHostWindowScope;
import '../nowplaying/queue_sheet.dart';
import '../platform/storage/stores.dart';
import '../platform/window/window_caption.dart';
import '../settings/settings_screen.dart';
import '../shell/bar_edit_pose.dart';
import '../shell/chrome_back.dart';
import '../shell/shell_library.dart';
import '../shell/shell_state.dart';
import '../shell/yoin_section.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/adaptive/yoin_window_info.dart';
import '../ui/component/cover_art.dart';
import '../ui/component/desktop_context_menu.dart' show ContextMenuOrigin;
import '../ui/component/spring_cross_fade.dart';
import '../ui/component/yoin_dialog.dart';
import '../ui/navigation/yoin_push_route.dart';
import 'desktop_focus_ink.dart' show desktopRectOf;
import 'desktop_history.dart';
import 'desktop_item_menu.dart';
import 'desktop_layout.dart';
import 'desktop_lyric_tools.dart';
import 'desktop_now_playing.dart';
import 'desktop_player_bar.dart';
import 'desktop_player_sheets.dart';
import 'desktop_rail.dart';
import 'desktop_search.dart';
import 'desktop_shell_frame.dart';
import 'desktop_shortcut_tokens.dart';
import 'desktop_strings.dart';
import 'desktop_title_row.dart';

/// The desktop shell's own state, which the window's shortcuts reach too (Android DesktopShellControls
/// plus the panel's open flag, which on Android is Now Playing's own).
class DesktopShellControls extends ChangeNotifier {
  bool _panelOpen = false;
  bool _focusOpen = false;
  bool _libraryOpen = false;
  double _libraryWidth = DesktopShellTokens.libraryDefaultWidth;
  double? _libraryDragWidth;
  bool _libraryTouched = false;
  NowPlayingDetailPage _page = NowPlayingDetailPage.lyrics;
  int _writeRequest = 0;

  /// The lyric tools of the window (the shell sets them while it is up).
  DesktopLyricSession? lyrics;

  /// Where the lyrics show now; null: nowhere.
  DesktopLyricSurface? get lyricSurface => _focusOpen
      ? DesktopLyricSurface.focus
      : (_panelOpen && _page == NowPlayingDetailPage.lyrics ? DesktopLyricSurface.panel : null);

  /// Ctrl+T: the playing song's lyrics have lines, and nothing the player opened is over them.
  bool get canTranslateLyrics => (lyrics?.canTranslate ?? false) && !playerSheetOpen;
  void translateLyrics() => lyrics?.tools.actions.onTranslate();

  /// Ctrl+C: lines are picked.
  bool get canCopyLyrics => (lyrics?.canCopy ?? false) && !playerSheetOpen;
  void copyLyrics() => lyrics?.tools.actions.onCopy();

  /// The lyrics search, the editor or the share sheet is up.
  bool get playerSheetOpen => lyrics?.sheets.isOpen ?? false;

  /// Another page was asked for: what the player opened over the window goes.
  void closePlayerSheets() => lyrics?.sheets.closeAll();

  /// Lines are being picked in sight: a sheet over the stage is newer than the panel, but Focus covers it.
  bool get _picking => (lyrics?.selecting ?? false) && (_focusOpen || !_sheetUp);

  /// The right panel (Lyrics / About / Note); closed by default.
  bool get panelOpen => _panelOpen;
  set panelOpen(bool value) => _set(() {
    closePlayerSheets();
    _panelOpen = value;
    // A Note press is answered once: the panel opened again later doesn't take the keyboard.
    if (!value) _writeRequest = 0;
  }, _panelOpen != value);

  /// Full-window Focus.
  bool get focusOpen => _focusOpen;
  set focusOpen(bool value) => _set(() {
    closePlayerSheets();
    _focusOpen = value;
  }, _focusOpen != value);

  /// The Library panel open (names, chips, its search) rather than the rail of covers (YOI-93). Kept.
  bool get libraryOpen => _libraryOpen;
  set libraryOpen(bool value) {
    if (_libraryOpen == value) return;
    _libraryTouched = true;
    _libraryOpen = value;
    notifyListeners();
    onLibraryChanged?.call(_libraryOpen, _libraryWidth);
  }

  /// The open panel's width as last dragged (folding keeps it for next time). Kept.
  double get libraryWidth => _libraryWidth;

  /// The width the gutter is being dragged to; null while no drag is under way.
  double? get libraryDragWidth => _libraryDragWidth;

  /// Where the open state and width are kept ([keepDesktopLibrary]).
  static const libraryOpenKey = 'desktop_library_open';
  static const libraryWidthKey = 'desktop_library_width';

  /// The open state and width to keep (the window stores them; AppChrome).
  void Function(bool open, double width)? onLibraryChanged;

  /// The stored open state and width, unless the user changed them meanwhile.
  void restoreLibrary({bool? open, double? width}) {
    if (_libraryTouched) return;
    _libraryOpen = open ?? _libraryOpen;
    _libraryWidth = width ?? _libraryWidth;
    notifyListeners();
  }

  /// The Library fills the content area now (the shell says; its section and pages decide it).
  ValueGetter<bool> libraryFullScreen = _never;

  /// Gives the content area back from the full-screen Library (the shell sets it).
  VoidCallback exitLibraryFullScreen = _nothing;

  static bool _never() => false;
  static void _nothing() {}

  /// The bar's Queue key: the queue comes up, or goes again (the shell sets it).
  VoidCallback toggleQueue = _nothing;

  /// The window has no room for the open Library beside the Now Playing panel: it shows the rail (the shell says).
  ValueGetter<bool> libraryCrowdedOut = _never;

  /// Ctrl+B, the panel's Collapse key, the rail's handle, a double-click on the gutter: the panel opens or
  /// folds to the rail; over the full-screen Library it gives the content area back first. Where only one of the
  /// two fits, asking for the Library closes the Now Playing panel (as opening that one folds the Library).
  void toggleLibrary() {
    if (libraryFullScreen()) {
      exitLibraryFullScreen();
      return;
    }
    if (libraryCrowdedOut()) {
      libraryOpen = true;
      panelOpen = false;
      return;
    }
    libraryOpen = !libraryOpen;
  }

  /// The gutter is being dragged: the panel follows [width] (already the rail or within the open range). Where
  /// only one side fits, the Now Playing panel gives way as it opens.
  void dragLibrary(double width) => _set(() {
    _libraryDragWidth = width;
    if (width > DesktopShellTokens.railWidth && libraryCrowdedOut()) _panelOpen = false;
  }, _libraryDragWidth != width);

  /// The drag ends: at the rail the panel folds (its open width kept for next time), else that width is kept.
  void endLibraryDrag() {
    final width = _libraryDragWidth;
    if (width == null) return;
    _libraryDragWidth = null;
    _libraryTouched = true;
    if (width <= DesktopShellTokens.railWidth) {
      _libraryOpen = false;
    } else {
      _libraryOpen = true;
      _libraryWidth = width;
    }
    notifyListeners();
    onLibraryChanged?.call(_libraryOpen, _libraryWidth);
  }

  /// The panel's page.
  NowPlayingDetailPage get page => _page;
  set page(NowPlayingDetailPage value) => _set(() => _page = value, _page != value);

  /// Ticks once per Note press: the panel's Note page takes the keyboard.
  int get writeRequest => _writeRequest;

  void _set(VoidCallback change, bool changed) {
    if (!changed) return;
    change();
    notifyListeners();
  }

  void toggleFocus() => focusOpen = !focusOpen;
  void togglePanel() => panelOpen = !panelOpen;

  /// Opens the panel (the bar's song, Ctrl+Shift+P, a system request to show Now Playing).
  void openPanel() {
    focusOpen = false;
    panelOpen = true;
  }

  /// The bar's Note key (and Ctrl+N): the panel on its Note page, writing at this second.
  void writeNote() {
    closePlayerSheets();
    _focusOpen = false;
    _page = NowPlayingDetailPage.note;
    _panelOpen = true;
    _writeRequest++;
    notifyListeners();
  }

  /// Esc / system back: what the player opened over the window (its top sheet alone), select mode, Focus, then the
  /// panel. True when it took the back. A sheet or dialog over the stage is newer than the panel beside it: the back
  /// is the sheet's.
  bool back() {
    if (lyrics?.sheets.close() ?? false) return true;
    if (_picking) {
      lyrics?.tools.selection.exit();
      return true;
    }
    if (_focusOpen) {
      focusOpen = false;
      return true;
    }
    if (_panelOpen && !_sheetUp) {
      panelOpen = false;
      return true;
    }
    return false;
  }

  bool get ownsBack => playerSheetOpen || _focusOpen || (_panelOpen && !_sheetUp);

  static bool get _sheetUp => DesktopHistory.instance.sheetOnTop;
}

/// Keeps the Library panel's open state and width in [store] (the Mac's settings `railExpanded` and
/// `libraryWidth`): what was stored comes back, and every change is written.
void keepDesktopLibrary(DesktopShellControls controls, KeyValueStore store) {
  controls.onLibraryChanged = (open, width) {
    unawaited(store.write(DesktopShellControls.libraryOpenKey, open ? '1' : '0').catchError((Object _) {}));
    unawaited(store.write(DesktopShellControls.libraryWidthKey, width.toStringAsFixed(1)).catchError((Object _) {}));
  };
  Future<void> restore() async {
    try {
      final open = await store.read(DesktopShellControls.libraryOpenKey);
      final width = double.tryParse(await store.read(DesktopShellControls.libraryWidthKey) ?? '');
      controls.restoreLibrary(open: open == null ? null : open == '1', width: width);
    } catch (_) {
      // Kept for this session.
    }
  }

  unawaited(restore());
}

/// The desktop shell (docs/design.md「桌面外壳」; prototype V1 with the owner's 2026-12-03 changes;
/// Android DesktopShellHost) around the app's own pages: [navigator] is the app Navigator — Home, and every
/// page pushed over it (album, artist, playlist, Settings, search) — here filling the stage.
///
/// The Library (YOI-93, the Mac's #591) is the panel beside the stage, never a page of the title row: the rail
/// or the open panel, resized by the gutter. Its Full screen is the shell's Library section with no page over
/// it — so it belongs to that place in the history: a page opened from it shows beside the panel, and Back
/// brings the full-screen Library again. Home (the title row's key, Ctrl+1) or its exit key gives the content
/// area back.
class DesktopShellHost extends ConsumerStatefulWidget {
  const DesktopShellHost({super.key, required this.controls, required this.navigator});

  final DesktopShellControls controls;
  final Widget navigator;

  @override
  ConsumerState<DesktopShellHost> createState() => _DesktopShellHostState();
}

class _DesktopShellHostState extends ConsumerState<DesktopShellHost> {
  final DesktopHistory _history = DesktopHistory.instance;
  DesktopShellControls get _controls => widget.controls;

  /// Focus and the panel take system back while open (Focus first; the window's back order otherwise); the title
  /// row's Back is the page's.
  late final ChromeBackEntry _back = ChromeBackEntry(
    () => _controls.back(),
    owns: () => _controls.ownsBack && !_history.goingBack,
    priority: ChromeBackPriority.nowPlaying,
  );
  WindowCaptionScope? _caption;

  /// The title row's search field (Ctrl+K focuses it) and the search page it brought up, while it is up.
  final FocusNode _searchFocus = FocusNode(debugLabel: 'desktop search field');
  DesktopLibrarySearchRoute? _searchRoute;

  /// The panel's notes and the words being written there: kept while the panel is closed.
  late final DesktopPanelNotes _panelNotes;

  /// The lyric tools the panel and Focus share, and what they open over the window.
  late final DesktopLyricSession _lyrics;
  late final ProviderSubscription<NowPlayingUiState> _playing;

  void _syncLyrics() => _lyrics.sync(_playing.read(), _controls.lyricSurface);

  @override
  void initState() {
    super.initState();
    _panelNotes = DesktopPanelNotes(ref);
    _lyrics = DesktopLyricSession(
      ref: ref,
      context: () => context,
      mounted: () => mounted,
      notes: () => _panelNotes.notes.notes,
    );
    _controls.lyrics = _lyrics;
    _playing = ref.listenManual(nowPlayingViewModelProvider, (_, _) => _syncLyrics());
    _syncLyrics();
    _controls.addListener(_syncLyrics);
    _lyrics.sheets.addListener(_syncBack);
    // Right clicks open the desktop menu at the pointer (YOI-93): the pointer's secondary presses are watched.
    ContextMenuOrigin.ensureInstalled();
    DesktopSearch.register(_search);
    _controls.addListener(_syncBack);
    _history.addListener(_syncBack);
    _controls.libraryFullScreen = _libraryFullScreen;
    _controls.exitLibraryFullScreen = _exitLibraryFullScreen;
    _controls.libraryCrowdedOut = _libraryCrowdedOut;
    _controls.toggleQueue = _queue;
    // The Library panel comes back as it was left (open or the rail, its width), once per window.
    if (_controls.onLibraryChanged == null) {
      try {
        keepDesktopLibrary(_controls, ref.read(keyValueStoreProvider));
      } catch (_) {
        // No store (a test without one): kept for this session.
      }
    }
    WidgetsBinding.instance.addPostFrameCallback((_) => _syncBack());
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final caption = WindowCaptionScope.maybeOf(context);
    if (!identical(caption?.appOwnsStrip, _caption?.appOwnsStrip)) {
      _releaseStrip();
      _caption = caption;
    }
    // The title row is drawn into the caption strip: it carries the window's drag handle itself.
    final strip = _caption?.appOwnsStrip;
    if (strip != null && !strip.value) WidgetsBinding.instance.addPostFrameCallback((_) => strip.value = true);
  }

  void _releaseStrip() {
    final strip = _caption?.appOwnsStrip;
    if (strip != null) WidgetsBinding.instance.addPostFrameCallback((_) => strip.value = false);
  }

  /// The back entry sits on the top route while Focus or the panel is open (re-seated as pages come).
  void _syncBack() {
    if (!mounted) return;
    final navigator = appNavigatorKey.currentState;
    if (_controls.ownsBack && navigator != null) {
      _back.attach(navigator);
    } else if (!_controls.ownsBack && _back.isAttached) {
      scheduleMicrotask(() {
        if (!_controls.ownsBack) _back.detach();
      });
    }
  }

  @override
  void dispose() {
    DesktopSearch.unregister(_search);
    // The window left the desktop shell: its search page (typed into from the title row) goes with it.
    final search = _searchRoute;
    if (search != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (search.isActive) search.navigator?.removeRoute(search);
      });
    }
    _searchFocus.dispose();
    _focusHeld.dispose();
    _releaseStrip();
    _controls.removeListener(_syncBack);
    _history.removeListener(_syncBack);
    _controls.removeListener(_syncLyrics);
    _lyrics.sheets.removeListener(_syncBack);
    if (identical(_controls.lyrics, _lyrics)) _controls.lyrics = null;
    if (_controls.libraryFullScreen == _libraryFullScreen) {
      _controls.libraryFullScreen = DesktopShellControls._never;
      _controls.exitLibraryFullScreen = DesktopShellControls._nothing;
      _controls.libraryCrowdedOut = DesktopShellControls._never;
      _controls.toggleQueue = DesktopShellControls._nothing;
    }
    _back.dispose();
    _playing.close();
    _lyrics.dispose();
    _panelNotes.dispose();
    super.dispose();
  }

  NavigatorState? get _navigator => appNavigatorKey.currentState;
  BuildContext? get _navigatorContext => appNavigatorKey.currentContext;

  void _select(YoinSection section) => ref.read(shellSectionProvider.notifier).select(section);

  void _goHome() {
    _closeSheet();
    _controls.focusOpen = false;
    _navigator?.popUntil((route) => route.isFirst);
    _select(YoinSection.home);
  }

  /// The Library fills the content area: its section, with no page over the shell.
  bool _libraryFullScreen() => ref.read(shellSectionProvider) == YoinSection.library && _history.stageDepth == 0;

  bool _libraryCrowdedOut() =>
      _controls.panelOpen &&
      !_controls.focusOpen &&
      !desktopLibraryLayout(MediaQuery.sizeOf(context).width, open: true, panelOpen: true).open;

  /// The panel's Full screen key: the Library fills the content area, or gives it back.
  void _toggleLibraryFullScreen() => _libraryFullScreen() ? _exitLibraryFullScreen() : _enterLibraryFullScreen();

  void _enterLibraryFullScreen() {
    _controls.focusOpen = false;
    openLibraryFromShell(ref);
  }

  void _exitLibraryFullScreen() => _select(YoinSection.home);

  /// The search (the title row's field or key, Ctrl+K, Open in Yoin): the results come up in the stage
  /// under the field, which takes the keyboard unless [focusField] is false (YOI-93; the Mac's search).
  void _search({bool focusField = true}) {
    _showSearchPage();
    if (focusField && _searchFocus.context != null) _searchFocus.requestFocus();
  }

  /// The search page, once: on top already, back to it from a page opened over it, or pushed — fading
  /// down from the stage's top edge. Where the window has no room for the field, the page has its own.
  void _showSearchPage() {
    final navigator = _navigator;
    if (navigator == null) return;
    final open = _searchRoute;
    if (open != null && open.isActive) {
      if (!open.isCurrent) navigator.popUntil((route) => route == open);
      return;
    }
    _closeSheet();
    _controls.focusOpen = false;
    ref.read(homeEditProvider.notifier).exit();
    final reveal = ref.read(memoriesRevealHandleProvider).controller;
    if (reveal != null && reveal.ownsBack) reveal.close();
    _searchRoute = openDesktopLibrarySearch(
      navigator,
      showField: _searchFocus.context == null,
      tapGroup: desktopSearchTapGroup,
    );
  }

  /// Esc in the field (or a press outside with nothing typed): the search page goes, and its query with it.
  void _closeSearch() {
    final navigator = _navigator;
    final open = _searchRoute;
    _searchRoute = null;
    if (navigator != null && open != null && open.isActive) {
      if (open.isCurrent) {
        navigator.pop();
      } else {
        navigator.removeRoute(open);
      }
    } else {
      ref.read(librarySearchProvider.notifier).clear();
    }
  }

  void _settings() {
    final navigator = _navigatorContext;
    if (navigator == null) return;
    _controls.focusOpen = false;
    _closeSheet();
    ref.read(homeEditProvider.notifier).exit();
    openSettings(navigator);
  }

  void _openRail(DesktopRailItem item) {
    final navigator = _navigatorContext;
    if (navigator == null) return;
    _controls.focusOpen = false;
    _closeSheet();
    if (_history.detailOnTopId == item.key) return;
    openHomeTarget(navigator, ref, item.target);
  }

  /// A rail cover's right click: its menu at the pointer (YOI-93).
  void _railMenu(DesktopRailItem item, Offset at) {
    final MediaId? artistId = switch (item.target) {
      HomeOpenAlbum(:final album) => album.artistId,
      _ => null,
    };
    unawaited(
      showDesktopItemMenu(
        context,
        position: at,
        item: DesktopMenuItem(
          kind: switch (item.kind) {
            DesktopRailKind.album => DesktopItemKind.album,
            DesktopRailKind.playlist => DesktopItemKind.playlist,
            DesktopRailKind.artist => DesktopItemKind.artist,
          },
          id: item.key,
          title: item.title,
          subtitle: item.subtitle.isEmpty ? null : item.subtitle,
          cover: item.cover,
          artistId: artistId,
          onOpen: () => _openRail(item),
        ),
      ),
    );
  }

  /// The sheet or dialog one of the window's own keys (Queue, Devices, Keyboard shortcuts) has up over the stage.
  ({String key, Route<dynamic> route})? _sheet;

  /// The keys stay in reach beside the stage's scrim: a key puts its own sheet away again, and takes the place of
  /// another's. Focus covers the stage, so it leaves first.
  void _toggleSheet(String key, Future<void> Function(BuildContext navigator) show) {
    final navigator = _navigatorContext;
    if (navigator == null) return;
    _controls.focusOpen = false;
    final open = _sheet?.key;
    if (_closeSheet() && open == key) return;
    final below = _history.top;
    unawaited(show(navigator));
    final route = _history.top;
    if (route != null && route != below) _sheet = (key: key, route: route);
  }

  /// Puts the window's own sheet away, with what was opened from it (a song's sheet over the queue); whatever was up
  /// before it stays. True when it was in sight.
  bool _closeSheet() {
    _controls.closePlayerSheets();
    final route = _sheet?.route;
    _sheet = null;
    final navigator = _navigator;
    if (navigator == null || route == null || !route.isActive) return false;
    if (_history.coveredByPage(route)) {
      navigator.removeRoute(route);
      return false;
    }
    navigator.popUntil((over) => identical(over, route));
    navigator.pop();
    return true;
  }

  void _queue() => _toggleSheet(
    'queue',
    (navigator) => showQueueSheet(navigator, onSkip: ref.read(nowPlayingViewModelProvider.notifier).skipTo),
  );

  final GlobalKey _barKey = GlobalKey();
  final ValueNotifier<bool> _focusHeld = ValueNotifier(false);

  /// Where the bar has the cover: Focus's grows out of it, and back into it.
  Rect? _barCover() {
    Element? find(Element? from, bool Function(Widget widget) test) {
      Element? found;
      void visit(Element e) {
        if (found != null) return;
        test(e.widget) ? found = e : e.visitChildElements(visit);
      }

      from?.visitChildElements(visit);
      return found;
    }

    final key = find(_barKey.currentContext as Element?, (w) => w.key == const ValueKey('desktop-bar-cover'));
    return desktopRectOf(find(key, (w) => w is CoverArt));
  }

  void _devices() => _toggleSheet('devices', showDevicesSheet);

  void _shortcuts() => _toggleSheet('shortcuts', showDesktopShortcuts);

  @override
  Widget build(BuildContext context) {
    final section = ref.watch(shellSectionProvider);
    final caption = _caption?.caption ?? WindowCaption.none;
    final captionActive = caption.active && caption.height > 0;
    final captionEnd = captionActive ? caption.buttonsRight + caption.buttonsWidth + DesktopShellTokens.gap : 0.0;
    final topInset = captionActive ? caption.height : MediaQuery.viewPaddingOf(context).top;
    return DesktopShellScope(
      active: true,
      child: Stack(
        fit: StackFit.expand,
        children: [
          ListenableBuilder(
            listenable: Listenable.merge([_controls, _history]),
            builder: (context, _) {
              final depth = _history.stageDepth;
              final fullScreen = section == YoinSection.library && depth == 0;
              return DesktopShellFrame(
                panelOpen: _controls.panelOpen && !_controls.focusOpen,
                focusOpen: _controls.focusOpen,
                libraryOpen: _controls.libraryOpen,
                libraryWidth: _controls.libraryWidth,
                libraryDragWidth: _controls.libraryDragWidth,
                libraryFullScreen: fullScreen,
                onLibraryDrag: _controls.dragLibrary,
                onLibraryDragEnd: _controls.endLibraryDrag,
                onLibraryToggle: _controls.toggleLibrary,
                captionHeight: captionActive ? caption.height : 0,
                captionButtonsCentre: captionActive ? caption.buttonsCentre : null,
                captionEndInset: captionEnd,
                titleRow: (context, insets) => ListenableBuilder(
                  listenable: _history,
                  builder: (context, _) => _TitleRow(
                    history: _history,
                    insets: insets,
                    dragArea: captionActive ? WindowCaptionDragArea(host: _caption!.host) : null,
                    onBack: () {
                      final nav = _navigator;
                      if (nav != null) unawaited(_history.back(nav));
                    },
                    onForward: () {
                      final nav = _navigator;
                      if (nav != null) _history.forward(nav);
                    },
                    onHome: _goHome,
                    onSearch: _search,
                    onShortcuts: _shortcuts,
                    onSettings: _settings,
                    searchField: (width) => DesktopSearchField(
                      width: width,
                      focusNode: _searchFocus,
                      onOpen: _showSearchPage,
                      onClose: _closeSearch,
                    ),
                  ),
                ),
                rail: _Rail(openKey: _openKey, onOpen: _openRail, onMenu: _railMenu, onExpand: _controls.toggleLibrary),
                libraryPanel: _LibraryPanel(
                  openKey: _openKey,
                  onOpen: _openRail,
                  onMenu: _railMenu,
                  onFullScreen: _toggleLibraryFullScreen,
                  onCollapse: _controls.toggleLibrary,
                ),
                stage: (context, resting) => _Stage(
                  resting: resting,
                  onExitFullScreen: fullScreen ? _exitLibraryFullScreen : null,
                  child: widget.navigator,
                ),
                panel: DesktopNowPlayingPanel(
                  page: _controls.page,
                  onPageChange: (page) => _controls.page = page,
                  onClose: () => _controls.panelOpen = false,
                  writeRequest: _controls.writeRequest,
                  notes: _panelNotes,
                  lyricTools: _lyrics,
                ),
                focusHeld: _focusHeld,
                focus: (context, enter, bar) => DesktopFocus(
                  open: _controls.focusOpen,
                  coverFrom: _barCover,
                  held: _focusHeld,
                  enter: enter,
                  bar: bar,
                  lyricTools: _lyrics,
                  onExit: () => _controls.focusOpen = false,
                  captionEndInset: captionEnd,
                  topInset: topInset,
                ),
                bar: KeyedSubtree(
                  key: _barKey,
                  child: _Bar(controls: _controls, onQueue: _queue, onDevices: _devices),
                ),
              );
            },
          ),
          // The lyrics search, the editor and the share sheet: over the rooms, Focus and the bar.
          DesktopPlayerSheets(controller: _lyrics.sheets, topInset: topInset),
        ],
      ),
    );
  }

  /// The detail page on top's id (the Library marks its cover or row).
  MediaId? get _openKey => _history.detailOnTopId is MediaId ? _history.detailOnTopId as MediaId : null;
}

class _TitleRow extends ConsumerWidget {
  const _TitleRow({
    required this.history,
    required this.insets,
    required this.dragArea,
    required this.onBack,
    required this.onForward,
    required this.onHome,
    required this.onSearch,
    required this.onShortcuts,
    required this.onSettings,
    required this.searchField,
  });

  final DesktopHistory history;
  final Widget Function(double width) searchField;
  final EdgeInsets insets;
  final Widget? dragArea;
  final VoidCallback onBack;
  final VoidCallback onForward;
  final VoidCallback onHome;
  final VoidCallback onSearch;
  final VoidCallback onShortcuts;
  final VoidCallback onSettings;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final section = ref.watch(shellSectionProvider);
    final home = ref.watch(homeViewModelProvider);
    final accountTitle = home is HomeContent ? home.accountTitle : null;
    final greeting = HomeStrings.of(context).greeting(ref.watch(homeGreetingProvider));
    final onShell = history.stageDepth == 0;
    ref.listen(homeAccountsProvider.select((all) => all.value?.where((a) => a.isActive).firstOrNull?.id), (last, now) {
      if (last != null && now != null && last != now) history.forgetForward();
    });
    return DesktopTitleRow(
      state: DesktopTitleRowState(
        canGoBack: history.canGoBack,
        canGoForward: history.canGoForward,
        // One Home key (YOI-93): lit on Home, not under the full-screen Library or a page.
        homeSelected: onShell && section == YoinSection.home,
        greeting: accountTitle == null ? null : greeting,
      ),
      captionInsets: insets,
      dragArea: dragArea,
      onBack: onBack,
      onForward: onForward,
      onHome: onHome,
      onSearch: onSearch,
      onShortcuts: onShortcuts,
      onSettings: onSettings,
      searchField: searchField,
      account: accountTitle == null
          ? null
          : HomeAccountButton(
              fallbackTitle: accountTitle,
              fallback: AccountMonogram(name: accountTitle),
              // The page on show is the last account's (the Mac goes Home too).
              onSwitch: onHome,
              onEditHome: () {
                onHome();
                ref.read(homeEditProvider.notifier).enter();
              },
            ),
    );
  }
}

/// The album playing now (the Library's dot).
MediaId? _playingAlbum(WidgetRef ref) =>
    ref.watch(nowPlayingViewModelProvider.select((s) => s is NowPlayingContent ? s.track.albumId : null));

/// The rail's covers: Home's shelf (what was played lately, then the playlists).
class _Rail extends ConsumerWidget {
  const _Rail({required this.openKey, required this.onOpen, required this.onMenu, required this.onExpand});

  final MediaId? openKey;
  final ValueChanged<DesktopRailItem> onOpen;
  final void Function(DesktopRailItem item, Offset position) onMenu;
  final VoidCallback onExpand;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final home = ref.watch(homeViewModelProvider);
    final items = home is HomeContent ? desktopRailItems(home) : const <DesktopRailItem>[];
    return DesktopRail(
      items: items,
      openKey: openKey,
      playingKey: _playingAlbum(ref),
      onOpen: onOpen,
      onMenu: onMenu,
      onExpand: onExpand,
    );
  }
}

/// The open panel's rows: the rail's shelf first, then the library's playlists, albums and artists as read.
class _LibraryPanel extends ConsumerWidget {
  const _LibraryPanel({
    required this.openKey,
    required this.onOpen,
    required this.onMenu,
    required this.onFullScreen,
    required this.onCollapse,
  });

  final MediaId? openKey;
  final ValueChanged<DesktopRailItem> onOpen;
  final void Function(DesktopRailItem item, Offset position) onMenu;
  final VoidCallback onFullScreen;
  final VoidCallback onCollapse;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final home = ref.watch(homeViewModelProvider);
    final library = ref.watch(libraryViewModelProvider);
    final shelf = home is HomeContent
        ? desktopRailItems(home)
        : const <DesktopRailItem>[];
    final rest = library is LibraryContent
        ? desktopLibraryPanelRest(playlists: library.playlists, albums: library.albums, artists: library.artists)
        : const <DesktopRailItem>[];
    return DesktopLibraryPanel(
      items: [...shelf, ...rest],
      loaded: library is LibraryContent && library.allSettled,
      openKey: openKey,
      playingKey: _playingAlbum(ref),
      onOpen: onOpen,
      onMenu: onMenu,
      onFullScreen: onFullScreen,
      onCollapse: onCollapse,
    );
  }
}

/// The stage: the app's pages at the stage's resting size (pages re-tier once as the panel starts to
/// move, never mid-spring), with no system insets (a room is not a screen edge), and the page's Play ▾ /
/// Shuffle at its top end while a detail page is on top (the touch bar's detail pose).
class _Stage extends StatelessWidget {
  const _Stage({required this.resting, required this.child, this.onExitFullScreen});

  final Size resting;
  final Widget child;

  /// The full-screen Library's Exit full screen key, at the head's end (null: not full screen).
  final VoidCallback? onExitFullScreen;

  @override
  Widget build(BuildContext context) {
    final media = MediaQuery.of(context);
    final info = YoinWindowInfo(resting.width, resting.height);
    return MediaQuery(
      data: media.copyWith(padding: EdgeInsets.zero, viewPadding: EdgeInsets.zero),
      child: NowPlayingHostWindowScope(
        window: info,
        child: YoinWindowScope(
          info: info,
          child: Stack(
            fit: StackFit.expand,
            children: [
              child,
              if (onExitFullScreen case final exit?)
                // It stands where a page's Shuffle stood: in once that page has gone.
                PositionedDirectional(
                  top: (DesktopShellTokens.libraryPageHead - DesktopShellTokens.toolSize) / 2,
                  end: DesktopShellTokens.pageActionsEnd,
                  child: _ComesInLate(
                    child: Material(
                      type: MaterialType.transparency,
                      child: DesktopRoundKey(
                        key: const ValueKey('desktop-library-exit-full-screen'),
                        icon: YoinSymbols.closeFullscreen,
                        label: DesktopStrings.of(context).libraryExitFullScreen,
                        onTap: exit,
                      ),
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _Bar extends ConsumerWidget {
  const _Bar({required this.controls, required this.onQueue, required this.onDevices});

  final DesktopShellControls controls;
  final VoidCallback onQueue;
  final VoidCallback onDevices;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final selected = ref.watch(shellSectionProvider);
    final edit = ref.watch(homeEditProvider);
    final hidden = ref.watch(homeLayoutProvider.select((l) => hiddenSections(l).length));
    final editController = ref.read(homeEditProvider.notifier);
    final pose = selected == YoinSection.home && edit.editing
        ? BarEditPose(
            editing: true,
            leftSlot: resolveEditLeftSlot(edit.undo.length, hidden),
            onLeftSlot: editController.barLeftSlot,
            onDone: editController.done,
          )
        : null;
    // Home's [Undo | Add] [Done] and the player change places in a cross-fade.
    return SpringCrossFade(
      childKey: pose != null,
      child: DesktopPlayerBar(
      editPose: pose,
      tools: DesktopBarTools(
        focusOpen: controls.focusOpen,
        panelOpen: controls.panelOpen,
        noteOpen: controls.panelOpen && controls.page == NowPlayingDetailPage.note,
      ),
      actions: DesktopBarActions(
        onTogglePanel: () => controls.panelOpen ? controls.panelOpen = false : controls.openPanel(),
        onFocus: controls.toggleFocus,
        onQueue: onQueue,
        onDevices: onDevices,
        onNote: controls.writeNote,
        // The title and artist: the song's album, on the stage (out of Focus first).
        onOpenAlbum: (playing) {
          final albumId = playing.track.albumId;
          final navigator = appNavigatorKey.currentContext;
          if (albumId == null || navigator == null) return;
          controls.focusOpen = false;
          unawaited(DetailRoutes.openAlbum(navigator, albumId));
        },
        // The heart held: the phone's Add to playlist sheet for the song, over whatever is showing (as Queue).
        onAddToPlaylist: (playing) {
          final navigator = appNavigatorKey.currentContext;
          if (navigator == null) return;
          unawaited(addToPlaylistFlow(navigator, [playing.track]));
        },
      ),
      ),
    );
  }
}

/// The keys, listed (HarmonyOS has no system shortcut list): the Keyboard shortcuts tip's text, then the
/// desktop shell's own.
Future<void> showDesktopShortcuts(BuildContext navigator) {
  final strings = DesktopStrings.of(navigator);
  final zh = Localizations.maybeLocaleOf(navigator)?.languageCode == 'zh';
  return showYoinDialog<void>(
    context: navigator,
    builder: (context) {
      final theme = Theme.of(context);
      final colors = theme.colorScheme;
      Widget row(String keys, String label) => Padding(
        padding: const EdgeInsets.symmetric(vertical: DesktopShellTokens.shortcutRowGap),
        child: Row(
          children: [
            SizedBox(
              width: DesktopShortcutTokens.keysWidth,
              child: Text(keys, style: theme.textTheme.labelLarge!.copyWith(color: colors.primary)),
            ),
            Expanded(child: Text(label, style: theme.textTheme.bodyMedium)),
          ],
        ),
      );
      return AlertDialog(
        title: Text(strings.keyboardShortcuts),
        content: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(HomeBubbleTip.keyboardShortcuts.text(zh: zh), style: theme.textTheme.bodyMedium),
              const SizedBox(height: DesktopShellTokens.shortcutListGap),
              row('Ctrl L', strings.focus),
              row('Ctrl T', NowPlayingStrings.of(context).cdTranslateLyrics),
              row('Ctrl N', strings.writeNote),
              row('Ctrl B', strings.libraryToggle),
              row('Ctrl R', NowPlayingStrings.of(context).repeat),
              row('Ctrl Alt U', strings.queue),
              row('Ctrl ↑ / ↓', strings.volumeKeys),
              row('Ctrl Shift ↓', strings.mute),
              row('Ctrl 4', MemoryLedgerStrings.of(context).title),
            ],
          ),
        ),
        actions: [TextButton(onPressed: () => Navigator.of(context).pop(), child: Text(strings.close))],
      );
    },
  );
}

/// Fades [child] in when it appears, over the part of the spring a pushed page fades in on ([YoinPushRoute.alphaOf]).
class _ComesInLate extends StatefulWidget {
  const _ComesInLate({required this.child});

  final Widget child;

  @override
  State<_ComesInLate> createState() => _ComesInLateState();
}

class _ComesInLateState extends State<_ComesInLate> with SingleTickerProviderStateMixin {
  late final SpringValue _in = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_in.value > 0) return;
    MediaQuery.disableAnimationsOf(context) ? _in.snapTo(1) : _in.animateTo(1);
  }

  @override
  void dispose() {
    _in.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _in.animation,
    child: widget.child,
    builder: (context, child) => Opacity(opacity: YoinPushRoute.alphaOf(enter: _in.value, cover: 0), child: child),
  );
}
