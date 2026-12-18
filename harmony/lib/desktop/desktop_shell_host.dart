import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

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
import '../library/library_search.dart' show librarySearchProvider;
import '../library/library_search_view.dart' show DesktopLibrarySearchRoute, openDesktopLibrarySearch;
import '../memories/memories_reveal_scope.dart';
import '../nowplaying/devices/devices_sheet.dart';
import '../nowplaying/note_logic.dart';
import '../nowplaying/now_playing_view_model.dart';
import '../nowplaying/overlay_controller.dart' show NowPlayingHostWindowScope;
import '../nowplaying/queue_sheet.dart';
import '../platform/window/window_caption.dart';
import '../settings/settings_screen.dart';
import '../shell/bar_edit_pose.dart';
import '../shell/chrome_back.dart';
import '../shell/detail_chrome.dart';
import '../shell/shell_library.dart';
import '../shell/shell_state.dart';
import '../shell/yoin_bottom_bar.dart' show BarExtraButton, BarPlaySplit;
import '../shell/yoin_section.dart';
import '../theme/tokens.dart';
import '../ui/adaptive/yoin_window_info.dart';
import '../ui/component/desktop_context_menu.dart' show ContextMenuOrigin;
import '../ui/component/yoin_dialog.dart';
import 'desktop_history.dart';
import 'desktop_item_menu.dart';
import 'desktop_layout.dart';
import 'desktop_now_playing.dart';
import 'desktop_player_bar.dart';
import 'desktop_rail.dart';
import 'desktop_search.dart';
import 'desktop_shell_frame.dart';
import 'desktop_strings.dart';
import 'desktop_title_row.dart';

/// The desktop shell's own state, which the window's shortcuts reach too (Android DesktopShellControls
/// plus the panel's open flag, which on Android is Now Playing's own).
class DesktopShellControls extends ChangeNotifier {
  bool _panelOpen = false;
  bool _focusOpen = false;
  bool _railExpanded = false;
  NowPlayingDetailPage _page = NowPlayingDetailPage.lyrics;
  int _writeRequest = 0;

  /// The right panel (Lyrics / About / Note); closed by default.
  bool get panelOpen => _panelOpen;
  set panelOpen(bool value) => _set(() => _panelOpen = value, _panelOpen != value);

  /// Full-window Focus.
  bool get focusOpen => _focusOpen;
  set focusOpen(bool value) => _set(() => _focusOpen = value, _focusOpen != value);

  /// The rail opened into a list (Ctrl+B or its key).
  bool get railExpanded => _railExpanded;
  set railExpanded(bool value) => _set(() => _railExpanded = value, _railExpanded != value);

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
  void toggleRail() => railExpanded = !railExpanded;

  /// Opens the panel (the bar's song, Ctrl+Shift+P, a system request to show Now Playing).
  void openPanel() {
    focusOpen = false;
    panelOpen = true;
  }

  /// The bar's Note key (and Ctrl+N): the panel on its Note page, writing at this second.
  void writeNote() {
    _focusOpen = false;
    _page = NowPlayingDetailPage.note;
    _panelOpen = true;
    _writeRequest++;
    notifyListeners();
  }

  /// Esc / system back: Focus first, then the panel. True when it took the back.
  bool back() {
    if (_focusOpen) {
      focusOpen = false;
      return true;
    }
    if (_panelOpen) {
      panelOpen = false;
      return true;
    }
    return false;
  }

  bool get ownsBack => _focusOpen || _panelOpen;
}

/// The desktop shell (docs/design.md「桌面外壳」; prototype V1 with the owner's 2026-12-03 changes;
/// Android DesktopShellHost) around the app's own pages: [navigator] is the app Navigator — Home or
/// Library as the touch shell shows them, and every page pushed over them (album, artist, playlist,
/// Settings, search) — here filling the stage.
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

  /// Focus and the panel take system back while open (Focus first; the window's back order otherwise).
  late final ChromeBackEntry _back = ChromeBackEntry(
    () => _controls.back(),
    owns: () => _controls.ownsBack,
    priority: ChromeBackPriority.nowPlaying,
  );
  WindowCaptionScope? _caption;

  /// The title row's search field (Ctrl+K focuses it) and the search page it brought up, while it is up.
  final FocusNode _searchFocus = FocusNode(debugLabel: 'desktop search field');
  DesktopLibrarySearchRoute? _searchRoute;

  @override
  void initState() {
    super.initState();
    // Right clicks open the desktop menu at the pointer (YOI-93): the pointer's secondary presses are watched.
    ContextMenuOrigin.ensureInstalled();
    DesktopSearch.register(_search);
    _controls.addListener(_syncBack);
    _history.addListener(_syncBack);
    _history.sectionShown(ref.read(shellSectionProvider));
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
    _releaseStrip();
    _controls.removeListener(_syncBack);
    _history.removeListener(_syncBack);
    _back.dispose();
    super.dispose();
  }

  NavigatorState? get _navigator => appNavigatorKey.currentState;
  BuildContext? get _navigatorContext => appNavigatorKey.currentContext;

  void _select(YoinSection section) => ref.read(shellSectionProvider.notifier).select(section);

  void _goHome() {
    _controls.focusOpen = false;
    _navigator?.popUntil((route) => route.isFirst);
    _select(YoinSection.home);
  }

  void _goLibrary() {
    _controls.focusOpen = false;
    openLibraryFromShell(ref);
  }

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
    ref.read(homeEditProvider.notifier).exit();
    openSettings(navigator);
  }

  void _openRail(DesktopRailItem item) {
    final navigator = _navigatorContext;
    if (navigator == null) return;
    _controls.focusOpen = false;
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

  void _queue() {
    final navigator = _navigatorContext;
    if (navigator == null) return;
    showQueueSheet(navigator, onSkip: ref.read(nowPlayingViewModelProvider.notifier).skipTo);
  }

  void _devices() {
    final navigator = _navigatorContext;
    if (navigator != null) showDevicesSheet(navigator);
  }

  void _shortcuts() {
    final navigator = _navigatorContext;
    if (navigator != null) showDesktopShortcuts(navigator);
  }

  @override
  Widget build(BuildContext context) {
    ref.listen(shellSectionProvider, (_, section) => _history.sectionShown(section));
    final caption = _caption?.caption ?? WindowCaption.none;
    final captionActive = caption.active && caption.height > 0;
    final captionEnd = captionActive ? caption.buttonsRight + caption.buttonsWidth + DesktopShellTokens.gap : 0.0;
    final topInset = captionActive ? caption.height : MediaQuery.viewPaddingOf(context).top;
    return DesktopShellScope(
      active: true,
      child: ListenableBuilder(
        listenable: _controls,
        builder: (context, _) => DesktopShellFrame(
          panelOpen: _controls.panelOpen && !_controls.focusOpen,
          focusOpen: _controls.focusOpen,
          railExpanded: _controls.railExpanded,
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
                if (nav != null) _history.back(nav, _select);
              },
              onForward: () {
                final nav = _navigator;
                if (nav != null) _history.forward(nav, _select);
              },
              onHome: _goHome,
              onLibrary: _goLibrary,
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
          rail: (context, expanded) => ListenableBuilder(
            listenable: _history,
            builder: (context, _) => _Rail(
              expanded: expanded,
              openKey: _history.detailOnTopId is MediaId ? _history.detailOnTopId as MediaId : null,
              onOpen: _openRail,
              onMenu: _railMenu,
              onToggleExpanded: _controls.toggleRail,
            ),
          ),
          stage: (context, resting) => _Stage(resting: resting, history: _history, child: widget.navigator),
          panel: DesktopNowPlayingPanel(
            page: _controls.page,
            onPageChange: (page) => _controls.page = page,
            onClose: () => _controls.panelOpen = false,
            writeRequest: _controls.writeRequest,
          ),
          focus: DesktopFocus(
            onExit: () => _controls.focusOpen = false,
            captionEndInset: captionEnd,
            topInset: topInset,
          ),
          bar: _Bar(controls: _controls, onQueue: _queue, onDevices: _devices),
        ),
      ),
    );
  }
}

class _TitleRow extends ConsumerWidget {
  const _TitleRow({
    required this.history,
    required this.insets,
    required this.dragArea,
    required this.onBack,
    required this.onForward,
    required this.onHome,
    required this.onLibrary,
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
  final VoidCallback onLibrary;
  final VoidCallback onSearch;
  final VoidCallback onShortcuts;
  final VoidCallback onSettings;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final section = ref.watch(shellSectionProvider);
    final home = ref.watch(homeViewModelProvider);
    final accountTitle = home is HomeContent ? home.accountTitle : null;
    final greeting = HomeStrings.of(context).greeting(ref.watch(homeGreetingProvider));
    final onShell = history.pageDepth == 0;
    return DesktopTitleRow(
      state: DesktopTitleRowState(
        canGoBack: history.canGoBack,
        canGoForward: history.canGoForward,
        homeSelected: onShell && section == YoinSection.home,
        librarySelected: onShell && section == YoinSection.library,
        greeting: accountTitle == null ? null : greeting,
      ),
      captionInsets: insets,
      dragArea: dragArea,
      onBack: onBack,
      onForward: onForward,
      onHome: onHome,
      onLibrary: onLibrary,
      onSearch: onSearch,
      onShortcuts: onShortcuts,
      onSettings: onSettings,
      searchField: searchField,
      account: accountTitle == null
          ? null
          : HomeAccountButton(
              fallbackTitle: accountTitle,
              fallback: AccountMonogram(name: accountTitle),
              onEditHome: () {
                onHome();
                ref.read(homeEditProvider.notifier).enter();
              },
            ),
    );
  }
}

class _Rail extends ConsumerWidget {
  const _Rail({
    required this.expanded,
    required this.openKey,
    required this.onOpen,
    required this.onMenu,
    required this.onToggleExpanded,
  });

  final bool expanded;
  final MediaId? openKey;
  final ValueChanged<DesktopRailItem> onOpen;
  final void Function(DesktopRailItem item, Offset position) onMenu;
  final VoidCallback onToggleExpanded;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final home = ref.watch(homeViewModelProvider);
    final items = home is HomeContent ? desktopRailItems(home) : const <DesktopRailItem>[];
    final playing = ref.watch(
      nowPlayingViewModelProvider.select((s) => s is NowPlayingContent ? s.track.albumId : null),
    );
    return DesktopRail(
      items: items,
      openKey: openKey,
      playingKey: playing,
      onOpen: onOpen,
      onMenu: onMenu,
      expanded: expanded,
      onToggleExpanded: onToggleExpanded,
    );
  }
}

/// The stage: the app's pages at the stage's resting size (pages re-tier once as the panel starts to
/// move, never mid-spring), with no system insets (a room is not a screen edge), and the page's Play ▾ /
/// Shuffle at its top end while a detail page is on top (the touch bar's detail pose).
class _Stage extends ConsumerWidget {
  const _Stage({required this.resting, required this.history, required this.child});

  final Size resting;
  final DesktopHistory history;
  final Widget child;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final media = MediaQuery.of(context);
    final info = YoinWindowInfo(resting.width, resting.height);
    final actions = ref.watch(topDetailActionsProvider);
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
              ListenableBuilder(
                listenable: history,
                builder: (context, _) {
                  if (actions == null || !history.detailOnTop) return const SizedBox.shrink();
                  return PositionedDirectional(
                    top: DesktopShellTokens.pageActionsTop,
                    end: DesktopShellTokens.pageActionsEnd,
                    child: DesktopPagePlayActions(actions: actions),
                  );
                },
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// A detail page's Play ▾ and Shuffle at the stage's top end (Android DesktopPagePlayActions): the
/// touch bar's detail pose, where the desktop shell has no such bar.
class DesktopPagePlayActions extends StatelessWidget {
  const DesktopPagePlayActions({super.key, required this.actions});

  final DetailPlayActions actions;

  @override
  Widget build(BuildContext context) {
    final strings = DesktopStrings.of(context);
    return Material(
      type: MaterialType.transparency,
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          SizedBox(
            width: BarTokens.splitWidth,
            child: BarPlaySplit(actions: actions, height: DesktopShellTokens.toolSize, shuffleInMenu: false),
          ),
          if (actions.onShuffle case final shuffle?) ...[
            const SizedBox(width: DesktopShellTokens.toolGap),
            BarExtraButton(
              icon: YoinSymbols.shuffle,
              label: strings.shuffle,
              size: DesktopShellTokens.toolSize,
              onTap: shuffle,
            ),
          ],
        ],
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
    return DesktopPlayerBar(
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
    );
  }
}

/// The keys, listed (HarmonyOS has no system shortcut list): the Keyboard shortcuts tip's text, then
/// the desktop shell's own three.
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
              width: DesktopShellTokens.shortcutKeysWidth,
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
              row('Ctrl N', strings.writeNote),
              row('Ctrl B', strings.library),
            ],
          ),
        ),
        actions: [TextButton(onPressed: () => Navigator.of(context).pop(), child: Text(strings.close))],
      );
    },
  );
}
