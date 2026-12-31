import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/ai/ai_settings.dart';
import '../data/lyrics/lyrics_registry.dart' show LyricsSearchSong;
import '../data/memory/memory_store.dart' show SongNote;
import '../data/tidecode/tide_code_providers.dart' show shareTideCodesProvider;
import '../home/lyric_highlight_view_model.dart' show lyricHighlightKeeperProvider;
import '../playback/playback_controller.dart';
import '../ui/component/ai_service_scope.dart';
import 'about_logic.dart';
import 'about_view_model.dart';
import 'closes_when_stale.dart';
import 'haptics.dart';
import 'lyric_tools.dart';
import 'lyrics_logic.dart';
import 'lyrics_selection.dart';
import 'lyrics_share.dart';
import 'lyrics_sheets.dart';
import 'now_playing_view_model.dart';
import 'nowplaying_strings.dart';
import 'playhead_clock.dart';
import 'share_content.dart';
import 'share_sheet.dart';

/// What the lyric tools do, for whoever shows them: Now Playing's screen (phone and tablet) and the desktop shell
/// (its Lyrics page and Focus). The keys, select mode and the follow flag are [tools]'s; the host says where the
/// sheets open and how the lines light up. Notifies when an action starts or ends (the keys wait meanwhile).
class LyricActions extends ChangeNotifier {
  LyricActions({
    required this.ref,
    required this.tools,
    required this.context,
    required this.mounted,
    required this.notes,
    this.sheetContext,
    this.onReveal,
    this.onGlow,
    this.onBeforeSelect,
  });

  final WidgetRef ref;
  final LyricToolsController tools;

  /// The host's own context (strings, the AI service's name) and whether it is still there.
  final BuildContext Function() context;
  final bool Function() mounted;

  /// The song's notes, for the share sheet.
  final List<SongNote> Function() notes;

  /// Under the Navigator the search, the editor and the share sheet open on (default: [context]'s).
  final BuildContext? Function()? sheetContext;

  /// New lines are on screen / the picked lines were taken: the host lights them.
  final VoidCallback? onReveal;
  final VoidCallback? onGlow;
  final VoidCallback? onBeforeSelect;

  /// An action is running (a search result or the editor applying): the keys wait.
  bool get busy => _busy;
  bool _busy = false;
  bool _disposed = false;

  /// What select mode belongs to: a song change or a lyrics swap leaves it. The search and the editor close with
  /// the song (Android: both states are the song's), so what they apply is never the next one's.
  final ValueNotifier<String?> _song = ValueNotifier(null);
  LyricsState? _lyrics;
  bool _translated = false;

  BuildContext? get _sheets => sheetContext == null ? context() : sheetContext!();

  @override
  void dispose() {
    _disposed = true;
    _song.dispose();
    super.dispose();
  }

  void _setBusy(bool value) {
    if (_disposed) return;
    _busy = value;
    notifyListeners();
  }

  /// Select mode ends with a song change, a lyrics swap, or the lyrics leaving the screen. Called in build; it
  /// leaves after the frame.
  void syncSelection(NowPlayingUiState state, {required bool onScreen}) {
    final song = state is NowPlayingContent ? state.songKey : null;
    final lyrics = state is NowPlayingContent ? state.lyrics : null;
    final stale = song != _song.value || lyrics != _lyrics || !onScreen;
    // The translations shown or hidden, by a tap or because one arrived; a song change clears them silently.
    final translated = state is NowPlayingContent && state.showTranslation;
    if (translated != _translated && song == _song.value) YoinHaptics.pluck(opening: translated);
    _translated = translated;
    _song.value = song;
    _lyrics = lyrics;
    if (stale && tools.selection.active) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted()) tools.selection.exit();
      });
    }
  }

  /// The lyric tools' actions for this song (LyricsTools).
  LyricToolsActions actionsFor(NowPlayingUiState state) {
    final content = state is NowPlayingContent ? state : null;
    final sheet = content?.lyrics is LyricsReady ? (content!.lyrics as LyricsReady).sheet : LyricSheet.empty;
    return LyricToolsActions(
      hasLyrics: !sheet.isEmpty,
      hasSyncedLyrics: sheet.isSynced,
      busy: _busy || (content?.translating ?? false),
      translating: content?.translating ?? false,
      showTranslation: content?.showTranslation ?? false,
      onTranslate: translate,
      onSearch: (from) => openSearch(content, from),
      onEdit: () => openEditor(content, sheet),
      onCopy: () => copy(content, sheet),
      onShare: () => share(content, sheet),
      onBeforeSelect: onBeforeSelect,
    );
  }

  /// Translate (Android onTranslateClick): the layer shown / hidden, or a
  /// translation looked up; the outcome speaks in the snackbar as Android's
  /// does. A later source's translation is offered with "Switch" (a Long
  /// snackbar, NowPlayingAccessories' lyricsTranslationSwitchOffers).
  Future<void> translate() async {
    final strings = NowPlayingStrings.of(context());
    final vm = ref.read(nowPlayingViewModelProvider.notifier);
    final playback = ref.read(playbackControllerProvider.notifier);
    final outcome = await vm.translateLyrics();
    if (!mounted()) return;
    switch (outcome) {
      case LyricsTranslateDone():
        _say(strings.msgLyricsTranslated);
      case LyricsTranslateOffer(:final providerName):
        playback.showMessage(
          strings.msgTranslationAvailable(providerName),
          actionLabel: strings.msgSwitch,
          long: true,
          onAction: () async {
            final applied = await vm.applyTranslationSwitch();
            if (applied != null) playback.showMessage(strings.msgLyricsTranslatedFrom(applied));
          },
        );
      case LyricsTranslateAlreadyIn(:final language):
        _say(strings.msgAlreadyLanguage(language));
      case LyricsTranslateKeyMissing():
        _say(strings.aiKeyMissing(AiServiceScope.read(context())));
      case LyricsTranslateFailed(:final message):
        _say(message);
      case LyricsTranslateToggled() || LyricsTranslateIgnored():
        break;
    }
  }

  void _say(String text) => ref.read(playbackControllerProvider.notifier).showMessage(text);

  Future<void> _run(Future<void> Function() action) async {
    if (_busy) return;
    _setBusy(true);
    try {
      await action();
    } finally {
      _setBusy(false);
    }
  }

  /// The song a sheet was opened for ([song]) is still the one playing.
  bool _plays(String? song) => switch (ref.read(nowPlayingViewModelProvider)) {
    NowPlayingContent(:final songKey) => songKey == song,
    _ => false,
  };

  /// [child] closes once [song] is over.
  Widget _whileSong(String? song, Widget child) =>
      ClosesWhenStale(listenable: _song, stale: () => _song.value != song, child: child);

  void openSearch(NowPlayingContent? content, Rect? from) {
    if (content == null) return;
    final strings = NowPlayingStrings.of(context());
    final track = content.track;
    final searched = LyricsSearchSong(
      title: track.title ?? '',
      artist: track.artist ?? '',
      durationMs: track.durationSec == null ? null : track.durationSec! * 1000,
    );
    if (searched.query.isEmpty) {
      _say(strings.msgNeedTitleArtist);
      return;
    }
    final sheets = _sheets;
    if (sheets == null) return;
    final song = content.songKey;
    // As the search opens, like Android: what is applied from it closes it.
    final picked = ref.read(nowPlayingViewModelProvider.notifier).showsPickedLyrics;
    showLyricsSearch(
      sheets,
      wrap: (child) => _whileSong(song, child),
      from: from,
      song: searched,
      onRestoreOriginal: picked ? () => _restoreOriginal(song, strings) : null,
      onApply: (hit) async {
        // Its lyrics took their time and the song moved on.
        if (!mounted() || !_plays(song)) return false;
        var applied = false;
        await _run(() async {
          applied = await ref
              .read(nowPlayingViewModelProvider.notifier)
              .applyLyrics(hit.lrc, provider: hit.providerName, providerSongId: hit.providerSongId);
        });
        if (!mounted()) return applied;
        if (applied) onReveal?.call();
        _say(applied ? lyricsAppliedMessage(strings, hit.providerName) : strings.msgCouldntApply);
        return applied;
      },
    );
  }

  /// "Use automatic lyrics"; null once they are back, else what the search says.
  Future<String?> _restoreOriginal(String song, NowPlayingStrings strings) async {
    if (!mounted() || !_plays(song)) return strings.msgCouldntApply;
    var outcome = LyricsRestoreOutcome.failed;
    await _run(() async => outcome = await ref.read(nowPlayingViewModelProvider.notifier).restoreOriginalLyrics());
    final error = switch (outcome) {
      LyricsRestoreOutcome.restored => null,
      LyricsRestoreOutcome.noneFound => strings.lyricsNoneFound,
      LyricsRestoreOutcome.failed || LyricsRestoreOutcome.songChanged => strings.msgCouldntApply,
    };
    // The next song is on: nothing of this one is said over it.
    if (!mounted() || outcome == LyricsRestoreOutcome.songChanged) return error;
    if (error == null) onReveal?.call();
    _say(error ?? strings.msgLyricsOriginalRestored);
    return error;
  }

  Future<void> openEditor(NowPlayingContent? content, LyricSheet sheet) async {
    final strings = NowPlayingStrings.of(context());
    final sheets = _sheets;
    if (sheets == null) return;
    final song = content?.songKey;
    final text = await showLyricsEditor(
      sheets,
      initialText: editableLyricsText(sheet.rows),
      wrap: (child) => _whileSong(song, child),
    );
    if (text == null || !mounted() || !_plays(song)) return;
    var applied = false;
    await _run(() async {
      applied = await ref.read(nowPlayingViewModelProvider.notifier).applyLyrics(text);
    });
    if (!mounted()) return;
    if (applied) onReveal?.call();
    _say(applied ? strings.msgLyricsApplied : strings.msgCouldntApply);
  }

  /// Copy: the picked lines in song order with the song's credit, then out of
  /// select mode (LyricsTools onCopyClick). HarmonyOS shows no copy
  /// confirmation of its own, so "Copied N lines" goes to the snackbar (as
  /// Android does below 13).
  /// [only]: that line alone (a right click on it), the pick left as it is.
  Future<void> copy(NowPlayingContent? content, LyricSheet sheet, {int? only}) async {
    final selected = only == null ? tools.selection.selected : {only};
    final lines = selectedLyricLines(sheet.rows, selected);
    if (content == null || lines.isEmpty) return;
    final strings = NowPlayingStrings.of(context());
    YoinHaptics.confirm();
    onGlow?.call();
    await Clipboard.setData(
      ClipboardData(
        text: lyricsClipboardText(
          lines,
          includeTranslation: content.showTranslation,
          strings: strings,
          songTitle: content.track.title,
          artist: content.track.artist,
          passageStarts: lyricPassageStarts(sheet.rows, selected),
        ),
      ),
    );
    if (!mounted()) return;
    _say(strings.lyricsCopied(lines.length));
    if (only == null) tools.selection.exit();
  }

  /// Share: the pick frozen into the share sheet (opened on 歌词); shared → out of select mode.
  /// [only]: that line alone, the pick left as it is.
  void share(NowPlayingContent? content, LyricSheet sheet, {int? only}) {
    final selected = only == null ? tools.selection.selected : {only};
    final lines = selectedLyricLines(sheet.rows, selected);
    if (content == null || lines.isEmpty) return;
    final selection = tools.selection;
    onGlow?.call();
    openShare(
      ShareRequest(
        ShareTab.lyrics,
        lyrics: shareLyricsPick(
          lines,
          lyricPassageStarts(sheet.rows, selected),
          showTranslation: content.showTranslation,
        ),
      ),
      onShared: only == null ? selection.exit : null,
    );
  }

  /// Share as image (Android ShareSheetRequestHost): the sheet on [request]'s
  /// tab, with everything the song on show can share frozen now — the sheet
  /// outlives a song change. Nothing opens when the song has nothing for that
  /// tab. Saved or shared from 歌词: Home's Lyric Cards keep the lines as the
  /// user's own pick.
  void openShare(ShareRequest request, {VoidCallback? onShared}) {
    final state = ref.read(nowPlayingViewModelProvider);
    if (state is! NowPlayingContent) return;
    final track = state.track;
    final lyrics = state.lyrics;
    final about = ref.read(nowPlayingAboutProvider).about;
    final content = nowPlayingShareContent(
      track: track,
      coverUrl: shareCoverUrl(ref.read(activeSourceProvider).value, track.coverArt),
      durationMs: state.durationMs ?? (track.durationSec ?? 0) * 1000,
      lyricRows: lyrics is LyricsReady ? lyrics.sheet.rows : const [],
      showTranslation: state.showTranslation,
      positionMs: ref.read(playheadClockProvider).positionMs(),
      aboutEntries: about is AboutReady ? about.entries : const [],
      credits: state.lyricCredits,
      notes: notes(),
      strings: NowPlayingStrings.of(context()),
      aiProvider: ref.read(aiSettingsProvider).value?.provider ?? AiProvider.gemini,
      lyrics: request.lyrics,
      aboutFocus: request.aboutFocus,
      noteId: request.noteId,
    );
    final sheets = _sheets;
    if (!content.has(request.tab) || sheets == null) return;
    final keeper = ref.read(lyricHighlightKeeperProvider);
    unawaited(
      showShareSheet(
        sheets,
        content: content,
        initialTab: request.tab,
        onMessage: _say,
        onShared: onShared,
        tideCodes: ref.read(shareTideCodesProvider),
        onKept: () {
          final pick = content.lyrics;
          if (pick == null || pick.lines.isEmpty) return;
          keeper.keepUserPick(
            track: track,
            lines: [for (final l in pick.lines) l.text],
            startMs: pick.lines.first.startMs,
          );
        },
      ),
    );
  }
}
