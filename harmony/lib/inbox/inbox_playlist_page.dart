/// A kept playlist's songs (YOI-63; Android ui/inbox/InboxPlaylistScreen.kt):
/// a NetEase / QQ Music playlist, a list split from text, or a Navidrome
/// share of several songs. One chip per account; the account's matches
/// (找到 n/m, 正在匹配…), 播放全部 (switching to that account first),
/// 存成歌单 there, 继续匹配 past the first 300, and per song: tap to play from
/// it, 搜索替换 or 删除 for one not found. A share's own audio plays first (原件直连).
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/inbox/inbox_models.dart';
import '../data/inbox/inbox_playlist_matcher.dart';
import '../data/inbox/inbox_providers.dart';
import '../data/model/model.dart';
import '../data/profile/profile.dart';
import '../data/source/music_source.dart';
import '../data/transfer/playlist_transfer.dart';
import '../library/library_search_view.dart' show LibrarySearchFieldLoader;
import '../playback/playback_controller.dart';
import '../settings/account_switch.dart';
import '../shell/bar_suppression.dart';
import '../ui/component/media_artwork.dart';
import '../ui/component/search_clear_button.dart';
import '../ui/component/spring_cross_fade.dart';
import '../ui/component/user_message.dart';
import '../ui/navigation/pushed_page_ground.dart';
import '../ui/navigation/yoin_push_route.dart';
import 'inbox_actions.dart';
import 'inbox_pane.dart';
import 'inbox_strings.dart';

void openInboxPlaylist(BuildContext context, String entryId) =>
    Navigator.of(context).push(YoinPushRoute<void>(builder: (_) => InboxPlaylistPage(entryId: entryId)));

class InboxPlaylistPage extends ConsumerStatefulWidget {
  const InboxPlaylistPage({super.key, required this.entryId});

  final String entryId;

  @override
  ConsumerState<InboxPlaylistPage> createState() => _InboxPlaylistPageState();
}

class _InboxPlaylistPageState extends ConsumerState<InboxPlaylistPage> {
  String? _profileId;
  bool _reading = true;

  @override
  void initState() {
    super.initState();
    // Songs not read yet (a share whose title came before its songs): read now.
    unawaited(
      ref.read(shareToInboxProvider).playlistOf(widget.entryId).whenComplete(() {
        if (mounted) setState(() => _reading = false);
      }),
    );
  }

  void _say(String text) {
    try {
      ref.read(playbackControllerProvider.notifier).showMessage(text);
    } catch (_) {}
  }

  Future<void> _play(Profile profile, InboxPlaylistMatch match, {int fromPosition = 0}) async {
    final strings = InboxStrings.of(context);
    final ordered = [...match.tracks]..sort((a, b) => a.position.compareTo(b.position));
    final tracks = <Track>[];
    var start = 0;
    for (final t in ordered) {
      final track = t.toTrack();
      if (track == null) continue;
      if (t.position < fromPosition) start = tracks.length + 1;
      tracks.add(track);
    }
    if (tracks.isEmpty) return _say(strings.playlistNoneFound);
    final container = ProviderScope.containerOf(context, listen: false);
    final active = await ref.read(inboxAccountsProvider).activeProfileId();
    if (active != profile.id && !await switchAccountFromShell(container, profile.id)) {
      return _say(strings.playlistPlayFailed);
    }
    await container
        .read(playbackControllerProvider.notifier)
        .playTracks(tracks, startIndex: start.clamp(0, tracks.length - 1));
  }

  Future<void> _save(Profile profile, InboxPlaylistMatch match, String name) async {
    final strings = InboxStrings.of(context);
    final ids = [
      for (final t in [...match.tracks]..sort((a, b) => a.position.compareTo(b.position))) ?t.toTrack()?.id,
    ];
    final write = await ref
        .read(inboxAccountsProvider)
        .withSource(profile.id, (source) => const PlaylistTransfer().writeTracks(name, ids, source));
    if (write?.created != null) {
      _say(strings.playlistSaved(profile.displayName, name, write!.added));
    } else {
      _say(strings.playlistSaveFailed);
    }
  }

  Future<void> _replace(Profile profile, int position, InboxPlaylistTrack song) async {
    final picked = await showModalBottomSheet<Track>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      builder: (_) => ChromeBarSuppression(
        child: _ReplaceSheet(
          profileId: profile.id,
          query: [song.title, song.artist].where((s) => s.isNotEmpty).join(' '),
        ),
      ),
    );
    if (picked == null) return;
    await ref
        .read(inboxRepositoryProvider)
        .setPlaylistTrack(
          widget.entryId,
          profile.id,
          profile.provider,
          position,
          inboxTrackMatchOf(position, picked, InboxPlaylistTrackMatch.picked),
        );
  }

  @override
  Widget build(BuildContext context) {
    ref.watch(inboxRevisionProvider);
    final strings = InboxStrings.of(context);
    final repository = ref.watch(inboxRepositoryProvider);
    final matcher = ref.read(inboxPlaylistMatcherProvider);
    final entry = repository.entry(widget.entryId);
    final playlist = repository.playlist(widget.entryId);
    final original = repository.original(widget.entryId);
    final profiles = ref.watch(inboxProfilesProvider).value ?? (const <Profile>[], null);
    final profile =
        profiles.$1.where((p) => p.id == (_profileId ?? profiles.$2)).firstOrNull ?? profiles.$1.firstOrNull;
    final text = Theme.of(context).textTheme;
    final colors = Theme.of(context).colorScheme;
    if (entry == null) {
      return const ChromeBarSuppression(child: Scaffold());
    }
    final match = profile == null ? null : repository.playlistMatch(widget.entryId, profile.id);
    return ChromeBarSuppression(
      child: PushedPageGround(color: colors.surface, child: Scaffold(
        appBar: AppBar(title: Text(entry.title, maxLines: 1, overflow: TextOverflow.ellipsis)),
        body: ValueListenableBuilder<InboxPlaylistMatchProgress?>(
          valueListenable: matcher.active,
          builder: (context, active, _) => ListView(
            padding: const EdgeInsets.fromLTRB(16, 8, 16, 32),
            children: [
              Row(
                children: [
                  SizedBox.square(
                    dimension: 72,
                    child: MediaArtwork(
                      url: entry.artworkUrl,
                      fallbackIcon: YoinSymbols.playlist,
                      letterName: entry.title,
                      radius: 12,
                    ),
                  ),
                  const SizedBox(width: 16),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(entry.title, style: text.titleLarge, maxLines: 2, overflow: TextOverflow.ellipsis),
                        Text(
                          [
                            if (playlist?.episode == true) strings.playlistEpisode else strings.kindPlaylist,
                            if ((playlist?.owner ?? entry.artist).isNotEmpty) playlist?.owner ?? entry.artist,
                          ].join(' · '),
                          style: text.bodyMedium?.copyWith(color: colors.onSurfaceVariant),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
              if (original != null && !original.expired) ...[
                const SizedBox(height: 12),
                FilledButton.tonalIcon(
                  icon: const Icon(YoinSymbols.playArrow),
                  label: Text(strings.originalPlay),
                  onPressed: () => unawaited(InboxActions.of(context, ref).playOriginal(widget.entryId)),
                ),
              ],
              const SizedBox(height: 16),
              if (profiles.$1.length > 1)
                Wrap(
                  spacing: 8,
                  children: [
                    for (final p in profiles.$1)
                      ChoiceChip(
                        label: Text(p.displayName),
                        selected: p.id == profile?.id,
                        onSelected: (_) => setState(() => _profileId = p.id),
                      ),
                  ],
                ),
              if (profile != null && playlist != null) ...[
                const SizedBox(height: 8),
                Text(
                  active != null && active.entryId == widget.entryId && active.profileId == profile.id
                      ? strings.playlistMatchingCount(active.done, active.total)
                      : match == null
                      ? strings.playlistQueued
                      : strings.playlistFoundCount(match.foundCount, match.effectiveTotal),
                  style: text.labelLarge,
                ),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: [
                    if (match != null && match.foundCount > 0) ...[
                      FilledButton.icon(
                        icon: const Icon(YoinSymbols.playArrow),
                        label: Text(strings.playlistPlayAll),
                        onPressed: () => unawaited(_play(profile, match)),
                      ),
                      OutlinedButton.icon(
                        icon: const Icon(YoinSymbols.libraryAdd),
                        label: Text(strings.playlistSave),
                        onPressed: () => unawaited(_save(profile, match, entry.title)),
                      ),
                    ],
                    if (match != null && match.checkedCount < playlist.tracks.length)
                      TextButton(
                        onPressed: () => matcher.continueMatching(widget.entryId, profile.id),
                        child: Text(strings.playlistContinueMatch(playlist.tracks.length - match.checkedCount)),
                      ),
                  ],
                ),
              ],
              const SizedBox(height: 8),
              if (playlist == null)
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 24),
                  child: _reading
                      ? const Center(child: CircularProgressIndicator())
                      : Text(strings.playlistUnreadable, style: text.bodyLarge),
                )
              else
                for (final (i, song) in playlist.tracks.indexed)
                  if (match?.byPosition[i]?.isRemoved != true)
                    _SongRow(
                      song: song,
                      match: match?.byPosition[i],
                      onPlay: profile == null || match == null
                          ? null
                          : () => unawaited(_play(profile, match, fromPosition: i)),
                      onReplace: profile == null ? null : () => unawaited(_replace(profile, i, song)),
                      onRemove: profile == null
                          ? null
                          : () => unawaited(
                              repository.setPlaylistTrack(widget.entryId, profile.id, profile.provider, i, null),
                            ),
                    ),
            ],
          ),
        ),
      ),),
    );
  }
}

class _SongRow extends StatelessWidget {
  const _SongRow({required this.song, required this.match, this.onPlay, this.onReplace, this.onRemove});

  final InboxPlaylistTrack song;
  final InboxPlaylistTrackMatch? match;
  final VoidCallback? onPlay;
  final VoidCallback? onReplace;
  final VoidCallback? onRemove;

  @override
  Widget build(BuildContext context) {
    final strings = InboxStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final m = match;
    final playable = m?.isPlayable == true && m?.status != InboxPlaylistTrackMatch.uncertain;
    return ListTile(
      contentPadding: EdgeInsets.zero,
      onTap: playable ? onPlay : null,
      leading: Icon(
        m == null
            ? YoinSymbols.musicNote
            : playable
            ? YoinSymbols.checkCircle
            : YoinSymbols.info,
        color: playable ? colors.primary : colors.onSurfaceVariant,
      ),
      title: Text(song.title, maxLines: 1, overflow: TextOverflow.ellipsis),
      subtitle: Text(
        [
          if (song.artist.isNotEmpty) song.artist,
          if (m?.status == InboxPlaylistTrackMatch.picked) strings.playlistPickedTag,
        ].join(' · '),
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
      ),
      trailing: m != null && m.isUnmatched
          ? PopupMenuButton<int>(
              icon: const Icon(YoinSymbols.moreVertical),
              onSelected: (v) => (v == 0 ? onReplace : onRemove)?.call(),
              itemBuilder: (_) => [
                PopupMenuItem(value: 0, child: Text(strings.playlistReplace)),
                PopupMenuItem(value: 1, child: Text(strings.playlistRemove)),
              ],
            )
          : null,
    );
  }
}

/// 搜索替换: the account's search, a tap picks the song.
class _ReplaceSheet extends ConsumerStatefulWidget {
  const _ReplaceSheet({required this.profileId, required this.query});

  final String profileId;
  final String query;

  @override
  ConsumerState<_ReplaceSheet> createState() => _ReplaceSheetState();
}

class _ReplaceSheetState extends ConsumerState<_ReplaceSheet> {
  late final TextEditingController _query = TextEditingController(text: widget.query);
  List<Track>? _results;

  /// Why the last search has no answer: not the same as finding nothing.
  Object? _error;
  bool _searching = false;
  int _serial = 0;

  @override
  void initState() {
    super.initState();
    unawaited(_search());
  }

  @override
  void dispose() {
    _query.dispose();
    super.dispose();
  }

  /// An emptied field is the sheet before a search: no songs of the last one, and none still on their way.
  void _onText(String text) {
    if (text.trim().isNotEmpty) return;
    setState(() {
      _serial++;
      _results = null;
      _error = null;
      _searching = false;
    });
  }

  Future<void> _search() async {
    final q = _query.text.trim();
    if (q.isEmpty) return;
    final serial = ++_serial;
    // Songs found before stay until the new ones come.
    setState(() => _searching = true);
    List<Track>? found;
    Object? error;
    try {
      found =
          await ref
              .read(inboxAccountsProvider)
              .withSource(widget.profileId, (MusicSource s) async => (await s.library.search(q)).tracks) ??
          const [];
    } catch (e) {
      error = e;
    }
    if (!mounted || serial != _serial) return;
    setState(() {
      _results = found;
      _error = error;
      _searching = false;
    });
  }

  @override
  Widget build(BuildContext context) {
    final strings = InboxStrings.of(context);
    final results = _results;
    final waiting = _searching && (results == null || results.isEmpty);
    return Padding(
      padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(context).bottom),
      child: SizedBox(
        height: MediaQuery.sizeOf(context).height * 0.7,
        child: Column(
          children: [
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              child: TextField(
                controller: _query,
                autofocus: true,
                textInputAction: TextInputAction.search,
                decoration: InputDecoration(
                  labelText: strings.playlistSearchTitle,
                  hintText: strings.playlistSearchHint,
                  prefixIcon: const Icon(YoinSymbols.search),
                  suffixIcon: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      LibrarySearchFieldLoader(searching: _searching && !waiting),
                      SearchClearButton(controller: _query, onCleared: () => _onText('')),
                    ],
                  ),
                ),
                onChanged: _onText,
                onSubmitted: (_) => unawaited(_search()),
              ),
            ),
            Expanded(
              // The wait, the empty line and each search's own list cross-fade.
              child: SpringCrossFade(
                childKey: waiting ? 'searching' : (results ?? _error ?? 'idle'),
                child: waiting
                    ? const Center(child: CircularProgressIndicator())
                    : results == null
                    ? _error == null
                          ? const SizedBox.shrink()
                          : Center(
                              child: Column(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  Text(
                                    userMessageText(context, _error, strings.sheetSearchFailed),
                                    textAlign: TextAlign.center,
                                  ),
                                  TextButton(
                                    onPressed: () => unawaited(_search()),
                                    child: Text(strings.sheetBarcodeRetry),
                                  ),
                                ],
                              ),
                            )
                    : results.isEmpty
                    ? Center(child: Text(strings.playlistSearchEmpty))
                    : ListView(
                        children: [
                          for (final t in results)
                            ListTile(
                              title: Text(t.title ?? '', maxLines: 1, overflow: TextOverflow.ellipsis),
                              subtitle: Text(
                                [?t.artist, ?t.album].join(' · '),
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                              ),
                              onTap: () => Navigator.of(context).pop(t),
                            ),
                        ],
                      ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
