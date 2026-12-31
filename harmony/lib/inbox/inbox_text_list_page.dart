/// 拆成歌单 (Inbox phase 1, #yoin:#120; Android ui/inbox/InboxTextList.kt):
/// pasted text read as a song list ([TextSongListParser]) shown for a
/// confirm before it is kept: a name, each song ticked (untick to leave it
/// out), title and artist swapped one by one or all at once. Kept as one
/// playlist entry (来自文本) whose songs are then matched in each account.
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/inbox/inbox_models.dart';
import '../data/inbox/inbox_providers.dart';
import '../data/inbox/text_song_list.dart';
import '../playback/playback_controller.dart';
import '../ui/component/cookie_tick.dart';
import '../ui/navigation/pushed_page_ground.dart';
import '../ui/navigation/yoin_push_route.dart';
import 'inbox_strings.dart';

/// Opens the confirm page for [list]; true once it was kept.
Future<bool> openInboxTextList(BuildContext context, TextSongList list) async =>
    await Navigator.of(context).push<bool>(YoinPushRoute<bool>(builder: (_) => InboxTextListPage(list: list))) ?? false;

class InboxTextListPage extends ConsumerStatefulWidget {
  const InboxTextListPage({super.key, required this.list, this.today});

  final TextSongList list;

  /// The date the default name carries (tests pin it).
  final DateTime? today;

  @override
  ConsumerState<InboxTextListPage> createState() => _InboxTextListPageState();
}

class _InboxTextListPageState extends ConsumerState<InboxTextListPage> {
  late final TextEditingController _name;
  late List<TextSong> _songs;
  late List<bool> _picked;
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    _songs = [...widget.list.songs];
    _picked = List.filled(_songs.length, true);
    _name = TextEditingController(text: widget.list.title ?? '');
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_name.text.isEmpty) {
      final day = widget.today ?? DateTime.now();
      final zh = InboxStrings.of(context).zh;
      _name.text = InboxStrings.of(
        context,
      ).textListDefaultName(zh ? '${day.month}月${day.day}日' : '${day.month}/${day.day}');
    }
  }

  @override
  void dispose() {
    _name.dispose();
    super.dispose();
  }

  int get _count => _picked.where((p) => p).length;

  Future<void> _save() async {
    if (_saving || _count == 0) return;
    setState(() => _saving = true);
    final strings = InboxStrings.of(context);
    final chosen = [
      for (final (i, s) in _songs.indexed)
        if (_picked[i]) s,
    ];
    final tracks = [
      for (final s in chosen) InboxPlaylistTrack(title: s.title, artists: [if (s.artist != null) s.artist!]),
    ];
    final name = _name.text.trim().isEmpty ? (widget.list.title ?? strings.kindPlaylist) : _name.text.trim();
    final artistLine = strings.artistLine([for (final s in chosen) ?s.artist]);
    final kept = await ref.read(inboxRepositoryProvider).keepTextPlaylist(name, artistLine, tracks);
    ref.read(inboxPlaylistMatcherProvider).enqueue(kept.entry.id);
    try {
      ref.read(playbackControllerProvider.notifier).showMessage(strings.quickAddAdded);
    } catch (_) {}
    if (mounted) Navigator.of(context).pop(true);
  }

  @override
  Widget build(BuildContext context) {
    final strings = InboxStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    return PushedPageGround(color: colors.surface, child: Scaffold(
      appBar: AppBar(
        title: Text(strings.textListTitle),
        actions: [
          IconButton(
            tooltip: strings.textListSwapAll,
            icon: const Icon(YoinSymbols.refresh),
            onPressed: () => setState(() => _songs = [for (final s in _songs) s.swapped()]),
          ),
        ],
      ),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 120),
        children: [
          TextField(
            controller: _name,
            decoration: InputDecoration(labelText: strings.textListName),
          ),
          const SizedBox(height: 8),
          Text(
            strings.textListPicked(_count, _songs.length),
            style: text.labelMedium?.copyWith(color: colors.onSurfaceVariant),
          ),
          for (final (i, s) in _songs.indexed)
            ListTile(
              contentPadding: EdgeInsets.zero,
              horizontalTitleGap: 4,
              leading: CookieTick(
                checked: _picked[i],
                onChanged: (v) => setState(() => _picked[i] = v),
                label: s.title,
              ),
              onTap: () => setState(() => _picked[i] = !_picked[i]),
              title: Text(s.title, maxLines: 1, overflow: TextOverflow.ellipsis),
              subtitle: Text(
                s.artist ?? strings.textListNoArtist,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: s.artist == null ? text.bodyMedium?.copyWith(color: colors.outline) : null,
              ),
              trailing: s.artist == null
                  ? null
                  : IconButton(
                      tooltip: strings.textListSwap,
                      icon: const Icon(YoinSymbols.unfoldMore),
                      onPressed: () => setState(() => _songs[i] = s.swapped()),
                    ),
            ),
        ],
      ),
      floatingActionButtonLocation: FloatingActionButtonLocation.centerFloat,
      floatingActionButton: FloatingActionButton.extended(
        onPressed: _count == 0 || _saving ? null : () => unawaited(_save()),
        icon: const Icon(YoinSymbols.watchLater),
        label: Text(strings.textListSave(_count)),
      ),
    ),);
  }
}
