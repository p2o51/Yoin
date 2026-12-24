/// The app's keyboard shortcuts on PC windows (MateBook 2in1, later
/// Windows): Android's twelve (ShellShortcuts.kt, iOS's Controls and Go
/// menus with Ctrl for ⌘ and Alt for ⌥) plus the Mac app's extras. One
/// Shortcuts/Actions layer around the chrome (AppChrome: above the Navigator
/// and Now Playing), so every page and overlay sees the same keys. Every
/// shortcut steps aside while a text field has focus (the key reaches the
/// field), and while its target can't act (no song: Space still activates
/// the focused button — a dialog's buttons share this window here, unlike
/// Android's). A chord takes its key once: holding it doesn't repeat it.
/// HarmonyOS has no system shortcut list (Android's Meta + /), so the keys
/// are listed only here and in the tip.
///
/// | Keys | Does |
/// | --- | --- |
/// | Space | play / pause |
/// | Ctrl+→ / Ctrl+← | next / previous |
/// | Ctrl+Alt+S | shuffle on / off |
/// | Ctrl+R | repeat all → one → off |
/// | Ctrl+D | heart / unheart the playing song (a service that keeps favorites) |
/// | Ctrl+Shift+P | open / close Now Playing (over the shell, Memories and Home edit mode close first) |
/// | Ctrl+L | Now Playing panel ⇄ full window (opens it first) |
/// | Ctrl+F | Now Playing focus (opens it first; where the cover can focus) |
/// | Ctrl+K | Library search (the desktop shell: its title row's search field) |
/// | Ctrl+, | Settings |
/// | Ctrl+1 / Ctrl+2 | Home / Library (back to the shell; Memories closes) |
/// | Ctrl+3 | Memories (not while Home is being edited) |
/// | Ctrl+4 | All Memories |
/// | Ctrl+[ | back, when something is open to close (never leaves the app) |
/// | Esc | back (the system back's path: the Navigator's maybePop); in a text field it leaves the field first (the Library search closes) |
/// | ← / → | seek −5 s / +5 s while Now Playing is open |
/// | Shift+F10, Menu key | the focused item's menu (its right click) |
///
/// In the desktop shell (docs/design.md「桌面外壳」, Android's desktop chords) Now Playing is the right
/// panel and Focus is full-window: Ctrl+Shift+P opens / closes the panel, Ctrl+L (and Ctrl+F) toggles
/// Focus, Ctrl+T shows, looks up or hides the lyrics' translation, Ctrl+C copies the picked lines while lyrics are
/// being picked, Ctrl+Alt+U shows / hides the queue, Ctrl+↑ / Ctrl+↓ turn Yoin's volume up / down (held, they keep
/// going) and Ctrl+Shift+↓ mutes it, Ctrl+N writes a note at this second (the panel's Note page), Ctrl+B opens the Library panel or
/// folds it to its rail (Ctrl+2: the full-screen Library, Ctrl+1: Home), ← / → seek while the panel or Focus is up, and Esc
/// closes the lyrics search, the editor or the share sheet, then leaves select mode, then Focus, then closes the
/// panel.
library;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart' show activeSourceProvider;
import '../data/source/music_source.dart' show Capability;
import '../desktop/desktop_player_bar.dart' show desktopVolumeProvider;
import '../desktop/desktop_search.dart' show DesktopSearch;
import '../desktop/desktop_shell_host.dart' show DesktopShellControls;
import '../desktop/desktop_shortcut_tokens.dart';
import '../home/home_edit.dart';
import '../library/library_search.dart' show librarySearchProvider;
import '../library/library_search_view.dart' show librarySearchRouteName;
import '../memories/ledger/memory_ledger_screen.dart' show MemoryLedgerScreen;
import '../memories/memories_reveal_scope.dart';
import '../nowplaying/lyrics_sheets.dart' show LyricsSearchRoute;
import '../nowplaying/overlay_controller.dart';
import '../nowplaying/player_snapshot.dart';
import '../playback/play_mode.dart';
import '../playback/playback_controller.dart';
import '../playback/playhead.dart';
import '../settings/settings_screen.dart';
import '../theme/tokens.dart';
import '../ui/component/desktop_input.dart';
import 'chrome_back.dart';
import 'shell_library.dart';
import 'shell_state.dart';
import 'yoin_section.dart';

class PlayPauseIntent extends Intent {
  const PlayPauseIntent();
}

class NextTrackIntent extends Intent {
  const NextTrackIntent();
}

class PreviousTrackIntent extends Intent {
  const PreviousTrackIntent();
}

class ToggleShuffleIntent extends Intent {
  const ToggleShuffleIntent();
}

/// Ctrl+R: the bar's repeat key (all → one → off).
class StepRepeatIntent extends Intent {
  const StepRepeatIntent();
}

/// Ctrl+Alt+U: the desktop shell's Queue key.
class ToggleQueueIntent extends Intent {
  const ToggleQueueIntent();
}

/// Ctrl+↑ / Ctrl+↓: the desktop shell's volume, by [delta] of the whole.
class StepVolumeIntent extends Intent {
  const StepVolumeIntent(this.delta);
  final double delta;
}

/// Ctrl+Shift+↓: the desktop shell's speaker key.
class ToggleMuteIntent extends Intent {
  const ToggleMuteIntent();
}

class ToggleFavoriteIntent extends Intent {
  const ToggleFavoriteIntent();
}

class ToggleNowPlayingIntent extends Intent {
  const ToggleNowPlayingIntent();
}

class ToggleFullWindowIntent extends Intent {
  const ToggleFullWindowIntent();
}

class ToggleFocusIntent extends Intent {
  const ToggleFocusIntent();
}

class OpenSearchIntent extends Intent {
  const OpenSearchIntent();
}

class OpenSettingsIntent extends Intent {
  const OpenSettingsIntent();
}

class YoinBackIntent extends Intent {
  const YoinBackIntent();
}

/// Ctrl+[ (Android ShellShortcut.Back): back only when something is open to close.
class GoBackIntent extends Intent {
  const GoBackIntent();
}

/// Ctrl+1 / Ctrl+2 / Ctrl+3 / Ctrl+4: the bar's destinations, Memories over Home and the All Memories page.
enum GoDestination { home, library, memories, allMemories }

class GoToIntent extends Intent {
  const GoToIntent(this.destination);
  final GoDestination destination;
}

/// Ctrl+N: the desktop shell's Note key (write a note at this second).
class WriteNoteIntent extends Intent {
  const WriteNoteIntent();
}

/// Ctrl+T: the desktop shell's Translate key.
class TranslateLyricsIntent extends Intent {
  const TranslateLyricsIntent();
}

/// Ctrl+C: copies the lyric lines picked in the desktop shell's select mode.
class CopyLyricsIntent extends Intent {
  const CopyLyricsIntent();
}

/// Ctrl+B: the desktop shell's Library panel, the rail of covers ⇄ the open panel.
class ToggleRailIntent extends Intent {
  const ToggleRailIntent();
}

class SeekByIntent extends Intent {
  const SeekByIntent(this.deltaMs);
  final int deltaMs;
}

/// The key map (Ctrl for the Mac app's ⌘).
const Map<ShortcutActivator, Intent> yoinShortcuts = {
  SingleActivator(LogicalKeyboardKey.space, includeRepeats: false): PlayPauseIntent(),
  SingleActivator(LogicalKeyboardKey.arrowRight, control: true, includeRepeats: false): NextTrackIntent(),
  SingleActivator(LogicalKeyboardKey.arrowLeft, control: true, includeRepeats: false): PreviousTrackIntent(),
  SingleActivator(LogicalKeyboardKey.keyS, control: true, alt: true, includeRepeats: false): ToggleShuffleIntent(),
  SingleActivator(LogicalKeyboardKey.keyR, control: true, includeRepeats: false): StepRepeatIntent(),
  SingleActivator(LogicalKeyboardKey.keyU, control: true, alt: true, includeRepeats: false): ToggleQueueIntent(),
  SingleActivator(LogicalKeyboardKey.arrowUp, control: true): StepVolumeIntent(DesktopShortcutTokens.volumeStep),
  SingleActivator(LogicalKeyboardKey.arrowDown, control: true): StepVolumeIntent(-DesktopShortcutTokens.volumeStep),
  SingleActivator(LogicalKeyboardKey.arrowDown, control: true, shift: true, includeRepeats: false): ToggleMuteIntent(),
  SingleActivator(LogicalKeyboardKey.keyD, control: true, includeRepeats: false): ToggleFavoriteIntent(),
  SingleActivator(LogicalKeyboardKey.keyP, control: true, shift: true, includeRepeats: false):
      ToggleNowPlayingIntent(),
  SingleActivator(LogicalKeyboardKey.keyL, control: true, includeRepeats: false): ToggleFullWindowIntent(),
  SingleActivator(LogicalKeyboardKey.keyF, control: true, includeRepeats: false): ToggleFocusIntent(),
  SingleActivator(LogicalKeyboardKey.keyK, control: true, includeRepeats: false): OpenSearchIntent(),
  SingleActivator(LogicalKeyboardKey.comma, control: true, includeRepeats: false): OpenSettingsIntent(),
  SingleActivator(LogicalKeyboardKey.digit1, control: true, includeRepeats: false): GoToIntent(GoDestination.home),
  SingleActivator(LogicalKeyboardKey.digit2, control: true, includeRepeats: false): GoToIntent(GoDestination.library),
  SingleActivator(LogicalKeyboardKey.digit3, control: true, includeRepeats: false): GoToIntent(GoDestination.memories),
  SingleActivator(LogicalKeyboardKey.digit4, control: true, includeRepeats: false):
      GoToIntent(GoDestination.allMemories),
  SingleActivator(LogicalKeyboardKey.bracketLeft, control: true, includeRepeats: false): GoBackIntent(),
  SingleActivator(LogicalKeyboardKey.keyN, control: true, includeRepeats: false): WriteNoteIntent(),
  SingleActivator(LogicalKeyboardKey.keyB, control: true, includeRepeats: false): ToggleRailIntent(),
  SingleActivator(LogicalKeyboardKey.keyT, control: true, includeRepeats: false): TranslateLyricsIntent(),
  SingleActivator(LogicalKeyboardKey.keyC, control: true, includeRepeats: false): CopyLyricsIntent(),
  SingleActivator(LogicalKeyboardKey.escape, includeRepeats: false): YoinBackIntent(),
  SingleActivator(LogicalKeyboardKey.arrowLeft): SeekByIntent(-DesktopInputTokens.seekStepMs),
  SingleActivator(LogicalKeyboardKey.arrowRight): SeekByIntent(DesktopInputTokens.seekStepMs),
  ...contextMenuShortcuts,
};

/// Ctrl+K asks the Library to open its search from its own pill (the
/// search route morphs out of the pill's rect). Library listens.
class LibrarySearchRequests extends Notifier<int> {
  @override
  int build() => 0;

  void request() => state++;
}

final librarySearchRequestsProvider = NotifierProvider<LibrarySearchRequests, int>(LibrarySearchRequests.new);

/// Library's search from anywhere in the shell (Ctrl+K, a long-press on
/// Library in the bar; Android LibraryViewModel.openSearchShortcut): Library
/// comes up, then opens its search from its pill once it has laid out. The
/// desktop shell has one search, in its title row (YOI-93): its results come
/// up under the field instead, Library staying where it was.
void openLibrarySearchShortcut(ProviderContainer container) {
  if (DesktopSearch.open(focusField: !container.read(librarySearchProvider).keyboardAway)) return;
  container.read(shellSectionProvider.notifier).select(YoinSection.library);
  WidgetsBinding.instance.addPostFrameCallback((_) => container.read(librarySearchRequestsProvider.notifier).request());
}

/// Whether the keyboard is typing into a text field now (every shortcut steps aside).
bool isTypingIntoTextField() {
  final context = FocusManager.instance.primaryFocus?.context;
  if (context == null || !context.mounted) return false;
  return context.widget is EditableText || context.findAncestorStateOfType<EditableTextState>() != null;
}

/// Wraps the chrome: the shortcuts, and a focus anchor so keys arrive even
/// before anything was focused (HarmonyOS starts with no primary focus).
class YoinShortcuts extends ConsumerStatefulWidget {
  const YoinShortcuts({
    super.key,
    required this.controller,
    required this.openNowPlaying,
    required this.navigator,
    required this.child,
    this.desktop,
  });

  final NowPlayingOverlayController controller;

  /// The desktop shell's panel, Focus and rail while the window shows it (null: the touch shell).
  final DesktopShellControls? desktop;

  /// Opens Now Playing the way the pill does (waits for a rebuilding queue).
  final VoidCallback openNowPlaying;

  /// The app's Navigator (Esc, Settings).
  final GlobalKey<NavigatorState> navigator;

  final Widget child;

  @override
  ConsumerState<YoinShortcuts> createState() => _YoinShortcutsState();
}

class _YoinShortcutsState extends ConsumerState<YoinShortcuts> {
  final FocusNode _anchor = FocusNode(debugLabel: 'YoinShortcuts', skipTraversal: true);

  @override
  void initState() {
    super.initState();
    FocusManager.instance.addListener(_ensureFocus);
    WidgetsBinding.instance.addPostFrameCallback((_) => _ensureFocus());
  }

  @override
  void dispose() {
    FocusManager.instance.removeListener(_ensureFocus);
    _anchor.dispose();
    super.dispose();
  }

  /// No primary focus = no key events at all: hold it on the anchor (an
  /// ancestor of every route), until a route or a field takes it. A scope
  /// above the anchor (the view's, where a field outside every route — the
  /// desktop shell's title row search — hands the focus back) reaches no
  /// shortcut either.
  void _ensureFocus() {
    if (!mounted) return;
    final primary = FocusManager.instance.primaryFocus;
    if (primary == null ||
        primary == FocusManager.instance.rootScope ||
        (primary is FocusScopeNode && _anchor.ancestors.contains(primary))) {
      _anchor.requestFocus();
    }
  }

  NowPlayingOverlayController get _np => widget.controller;
  PlaybackController get _playback => ref.read(playbackControllerProvider.notifier);
  bool get _hasTrack => ref.read(playerSnapshotProvider).hasTrack;
  MemoriesRevealHandle get _memories => ref.read(memoriesRevealHandleProvider);
  bool get _homeEditing => ref.read(homeEditProvider).editing;

  /// Like needs a service that keeps favorites (Android ServiceFeatureCatalog.supportsFavorites).
  bool get _canLike {
    final track = ref.read(playbackControllerProvider).current;
    final source = ref.read(activeSourceProvider).value;
    return track != null &&
        source != null &&
        source.provider == track.id.provider &&
        source.capabilities.contains(Capability.favorites);
  }

  /// Something in the window would take a back now (a pushed page, a sheet,
  /// Now Playing, edit mode, Memories, the column): at the root Ctrl+[ never
  /// sends the app to the background.
  bool get _canGoBack => (widget.navigator.currentState?.canPop() ?? false) || ChromeBackEntry.anyTakesBack;

  void _toggleShuffle() {
    final now = ref.read(playbackControllerProvider);
    _playback.setPlayMode(shuffle: !now.shuffle, repeat: now.repeat);
  }

  void _stepRepeat() {
    final now = ref.read(playbackControllerProvider);
    _playback.setMode(PlayMode.of(now.repeat, now.shuffle).nextRepeat());
  }

  /// To whole tenths, as the Mac app's (a level the slider left between two goes on from there).
  void _stepVolume(double delta) {
    final level = ref.read(desktopVolumeProvider);
    ref.read(desktopVolumeProvider.notifier).setLevel(((level + delta) * 10).round() / 10);
  }

  /// Memories leaves with Home's feed (Android dismissMemoriesIfActive).
  void _closeMemories() {
    final reveal = _memories.controller;
    if (reveal != null && reveal.ownsBack) reveal.close();
  }

  /// The Go keys land on the shell itself: a full-window player and the
  /// pages pushed over the shell (the Library search among them) give way.
  /// On Android they belong to the shell window alone; here every page
  /// shares the keys, so Home means going back to it.
  void _backToShell() {
    _clearNowPlayingForPage();
    widget.navigator.currentState?.popUntil((route) => route.isFirst);
  }

  void _goTo(GoDestination destination) {
    final sections = ref.read(shellSectionProvider.notifier);
    switch (destination) {
      case GoDestination.home:
        _backToShell();
        sections.select(YoinSection.home);
        _closeMemories();
      case GoDestination.library:
        _clearNowPlayingForPage();
        openLibraryFromShell(ref, navigator: widget.navigator);
      case GoDestination.memories:
        _backToShell();
        sections.select(YoinSection.home);
        _memories.open();
      case GoDestination.allMemories:
        _openAllMemories();
    }
  }

  /// Its own page over the one that is up (Android openMemoryLedger); that page already, it stays. The sheets and
  /// dialogs above go first, as with the other Go keys: under one, the page would be opened a second time.
  void _openAllMemories() {
    final navigator = widget.navigator.currentState;
    if (navigator == null) return;
    _clearNowPlayingForPage();
    navigator.popUntil((route) => route is! PopupRoute);
    if (_topRouteName(navigator) == MemoryLedgerScreen.routeName) return;
    ref.read(homeEditProvider.notifier).exit();
    MemoryLedgerScreen.open(navigator.context);
  }

  String? _topRouteName(NavigatorState navigator) {
    String? top;
    // popUntil with an always-true predicate pops nothing: it reads the top route.
    navigator.popUntil((route) {
      top = route.settings.name;
      return true;
    });
    return top;
  }

  /// Opens Now Playing as the shell's own way in does (Android
  /// openNowPlayingFromShell; with nothing playing, Library instead): over the shell, Memories closes and Home
  /// leaves edit mode first (the bar's pill isn't there in either), so
  /// closing the player lands on the feed. Over a pushed page they wait
  /// under it.
  void _openNowPlaying() {
    if (!_hasTrack) {
      // Nothing to play: Library, where something can be picked, as the pill does (owner 2026-12-02).
      openLibraryFromShell(ref, navigator: widget.navigator);
      return;
    }
    if (!(widget.navigator.currentState?.canPop() ?? false)) {
      _closeMemories();
      ref.read(homeEditProvider.notifier).exit();
    }
    widget.openNowPlaying();
  }

  /// Opens Now Playing if needed, then runs [then] once it is up.
  void _withNowPlaying(VoidCallback then) {
    if (_np.expanded) {
      then();
      return;
    }
    _openNowPlaying();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted && _np.expanded) then();
    });
  }

  /// The pages under a full-window player are hidden: leave it (the side panel stays). In the desktop
  /// shell, Focus is the full-window one.
  void _clearNowPlayingForPage() {
    widget.desktop?.closePlayerSheets();
    widget.desktop?.focusOpen = false;
    if (_np.expanded && !_np.panelOpen) _np.close();
  }

  DesktopShellControls? get _desktop => widget.desktop;

  /// Ctrl+Shift+P: the player in or out — the desktop shell's panel, or the overlay.
  void _toggleNowPlaying() {
    final desktop = _desktop;
    if (desktop != null && desktop.panelOpen) {
      desktop.panelOpen = false;
    } else if (desktop != null && _hasTrack) {
      desktop.openPanel();
    } else if (_np.expanded) {
      _np.close();
    } else {
      _openNowPlaying();
    }
  }

  /// The desktop shell's panel or Focus is up (where ← / → seek).
  bool get _desktopPlayerShown => _desktop != null && (_desktop!.panelOpen || _desktop!.focusOpen);

  void _seekBy(int delta) {
    final head = ref.read(playheadProvider);
    final now = head.positionAt(ref.read(playbackClockProvider).wallMs());
    _playback.seekTo(now + delta);
  }

  void _openSettings() {
    final navigator = widget.navigator.currentState;
    if (navigator == null) return;
    _clearNowPlayingForPage();
    if (_topRouteName(navigator) == settingsRouteName) return;
    // As the shell's own way in (Android navigateToSettingsFromShell).
    _closeMemories();
    ref.read(homeEditProvider.notifier).exit();
    openSettings(navigator.context);
  }

  /// Esc: out of a text field first (the Library search closes outright, as
  /// on Android and the Mac), otherwise the system back's path.
  void _back() {
    if (isTypingIntoTextField()) {
      final field = FocusManager.instance.primaryFocus!;
      final route = ModalRoute.of(field.context!);
      // So does the lyrics search; the lyrics editor keeps what was typed until the next Esc.
      if (route?.settings.name == librarySearchRouteName || route is LyricsSearchRoute) {
        route!.navigator?.maybePop();
      } else {
        field.unfocus();
      }
      return;
    }
    // What the player opened over the whole window is above everything.
    if ((_desktop?.playerSheetOpen ?? false) && _desktop!.back()) return;
    // The desktop shell: select mode and Focus first, then the panel; under a card over the whole window (the account menu).
    if (!ChromeBackEntry.ownedAbove(ChromeBackPriority.nowPlaying) && (_desktop?.back() ?? false)) return;
    widget.navigator.currentState?.maybePop();
  }

  void _openSearch() {
    _clearNowPlayingForPage();
    ref.read(homeEditProvider.notifier).exit();
    _closeMemories();
    if (mounted) openLibrarySearchShortcut(ref.container);
  }

  @override
  Widget build(BuildContext context) {
    final actions = <Type, Action<Intent>>{
      PlayPauseIntent: _KeyAction<PlayPauseIntent>((_) => _playback.togglePlayPause(), when: () => _hasTrack),
      NextTrackIntent: _KeyAction<NextTrackIntent>((_) => _playback.next(), when: () => _hasTrack),
      PreviousTrackIntent: _KeyAction<PreviousTrackIntent>((_) => _playback.previous(), when: () => _hasTrack),
      ToggleShuffleIntent: _KeyAction<ToggleShuffleIntent>((_) => _toggleShuffle(), when: () => _hasTrack),
      StepRepeatIntent: _KeyAction<StepRepeatIntent>((_) => _stepRepeat(), when: () => _hasTrack),
      ToggleQueueIntent: _KeyAction<ToggleQueueIntent>(
        (_) => _desktop?.toggleQueue(),
        when: () => _desktop != null && _hasTrack,
      ),
      StepVolumeIntent: _KeyAction<StepVolumeIntent>((i) => _stepVolume(i.delta), when: () => _desktop != null),
      ToggleMuteIntent: _KeyAction<ToggleMuteIntent>(
        (_) => ref.read(desktopVolumeProvider.notifier).toggleMute(),
        when: () => _desktop != null,
      ),
      ToggleFavoriteIntent: _KeyAction<ToggleFavoriteIntent>(
        (_) => _playback.toggleFavorite(),
        when: () => _hasTrack && _canLike,
      ),
      ToggleNowPlayingIntent: _KeyAction<ToggleNowPlayingIntent>(
        // With nothing playing it goes to Library (_openNowPlaying), as the pill does.
        (_) => _toggleNowPlaying(),
      ),
      ToggleFullWindowIntent: _KeyAction<ToggleFullWindowIntent>(
        (_) => _desktop != null ? _desktop!.toggleFocus() : _withNowPlaying(_np.toggleFullscreen),
        when: () => _desktop != null ? (_desktop!.focusOpen || _hasTrack) : (_np.expanded || _hasTrack),
      ),
      // Tolerant: focus exists only where the cover can grow; the
      // controller ignores the call elsewhere.
      ToggleFocusIntent: _KeyAction<ToggleFocusIntent>(
        (_) => _desktop != null ? _desktop!.toggleFocus() : _withNowPlaying(_np.toggleFocus),
        when: () => _desktop != null ? (_desktop!.focusOpen || _hasTrack) : (_np.expanded || _hasTrack),
      ),
      WriteNoteIntent: _KeyAction<WriteNoteIntent>((_) => _desktop?.writeNote(), when: () => _desktop != null && _hasTrack),
      ToggleRailIntent: _KeyAction<ToggleRailIntent>((_) => _desktop?.toggleLibrary(), when: () => _desktop != null),
      TranslateLyricsIntent: _KeyAction<TranslateLyricsIntent>(
        (_) => _desktop?.translateLyrics(),
        when: () => _desktop?.canTranslateLyrics ?? false,
      ),
      CopyLyricsIntent: _KeyAction<CopyLyricsIntent>(
        (_) => _desktop?.copyLyrics(),
        when: () => _desktop?.canCopyLyrics ?? false,
      ),
      OpenSearchIntent: _KeyAction<OpenSearchIntent>((_) => _openSearch()),
      OpenSettingsIntent: _KeyAction<OpenSettingsIntent>((_) => _openSettings()),
      YoinBackIntent: _KeyAction<YoinBackIntent>((_) => _back(), whileTyping: true),
      GoBackIntent: _KeyAction<GoBackIntent>((_) => widget.navigator.currentState?.maybePop(), when: () => _canGoBack),
      // Memories never opens over edit mode (as Home's own way in).
      GoToIntent: _GoToAction(_goTo, editing: () => _homeEditing),
      SeekByIntent: _KeyAction<SeekByIntent>(
        (i) => _seekBy(i.deltaMs),
        when: () => (_np.expanded || _desktopPlayerShown) && _hasTrack,
      ),
      // Tab never leaves the Flutter view: at the end of the order it wraps
      // instead of handing the key to ArkUI, whose own focus box then drew a
      // grey band over the window (device QA n_12/n_13).
      NextFocusIntent: _TraversalAction<NextFocusIntent>((n) => n.nextFocus()),
      PreviousFocusIntent: _TraversalAction<PreviousFocusIntent>((n) => n.previousFocus()),
    };
    return Shortcuts(
      shortcuts: yoinShortcuts,
      child: Actions(
        actions: actions,
        child: Focus(
          focusNode: _anchor,
          autofocus: true,
          includeSemantics: false,
          // The keyboard focus ring, drawn once for whatever has focus.
          child: YoinFocusRingLayer(ignore: _anchor, child: widget.child),
        ),
      ),
    );
  }
}

/// A shortcut's action: off while typing or while [when] says it can't act,
/// so the key goes on to the field / the focused control.
class _KeyAction<T extends Intent> extends Action<T> {
  _KeyAction(this._invoke, {bool Function()? when, this.whileTyping = false}) : _when = when;

  final void Function(T intent) _invoke;
  final bool Function()? _when;

  /// Esc acts in a text field too (it leaves the field).
  final bool whileTyping;

  @override
  bool isEnabled(T intent) => (whileTyping || !isTypingIntoTextField()) && (_when?.call() ?? true);

  @override
  Object? invoke(T intent) {
    _invoke(intent);
    return null;
  }
}

/// Ctrl+1/2/3/4: off while typing; Memories also while Home is being edited.
class _GoToAction extends _KeyAction<GoToIntent> {
  _GoToAction(void Function(GoDestination) go, {required this.editing}) : super((i) => go(i.destination));

  final bool Function() editing;

  @override
  bool isEnabled(GoToIntent intent) =>
      super.isEnabled(intent) && !(intent.destination == GoDestination.memories && editing());
}

/// Tab / Shift+Tab: move focus and always keep the key, wrapping at the ends
/// (the framework hands an unmoved Tab to the platform).
class _TraversalAction<T extends Intent> extends Action<T> {
  _TraversalAction(this._move);

  final bool Function(FocusNode node) _move;

  @override
  Object? invoke(T intent) {
    final node = FocusManager.instance.primaryFocus;
    if (node == null) return null;
    if (!_move(node)) {
      // At the end: start over from the top of the nearest scope.
      final scope = node.nearestScope;
      if (scope != null) {
        final order = scope.traversalDescendants.where((n) => n.canRequestFocus && !n.skipTraversal).toList();
        if (order.isNotEmpty) (intent is PreviousFocusIntent ? order.last : order.first).requestFocus();
      }
    }
    return null;
  }
}
