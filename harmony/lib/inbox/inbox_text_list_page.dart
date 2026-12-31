/// 拆成歌单 (Inbox phase 1, #yoin:#120; Android ui/inbox/InboxTextList.kt):
/// pasted text read as a song list shown for a confirm before it is kept: a
/// name, and its lines ([InboxTextLines]). Kept as one playlist entry
/// (来自文本) whose songs are then matched in each account.
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/inbox/image/copied_things.dart';
import '../data/inbox/inbox_models.dart';
import '../data/inbox/inbox_providers.dart';
import '../data/inbox/text_song_list.dart';
import '../playback/playback_controller.dart';
import '../ui/navigation/pushed_page_ground.dart';
import '../ui/navigation/yoin_push_route.dart';
import 'inbox_strings.dart';
import 'inbox_text_lines.dart';

/// Opens the confirm page for [text]; true once it was kept.
Future<bool> openInboxTextList(BuildContext context, String text) async =>
    await Navigator.of(context).push<bool>(YoinPushRoute<bool>(builder: (_) => InboxTextListPage(text: text))) ?? false;

class InboxTextListPage extends ConsumerStatefulWidget {
  const InboxTextListPage({super.key, required this.text, this.today});

  final String text;

  /// The date the default name carries (tests pin it).
  final DateTime? today;

  @override
  ConsumerState<InboxTextListPage> createState() => _InboxTextListPageState();
}

class _InboxTextListPageState extends ConsumerState<InboxTextListPage> {
  late final _list = TextSongListParser.parse(widget.text);
  late final _name = TextEditingController(text: _list.title ?? '');
  late CopiedText _text = CopiedText.of(widget.text, _list, TextSongRule.auto);
  bool _saving = false;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_name.text.isEmpty) {
      final day = widget.today ?? DateTime.now();
      final strings = InboxStrings.of(context);
      _name.text = strings.textListDefaultName(
        strings.zh ? '${day.month}月${day.day}日' : '${day.month}/${day.day}', // i18n-allow
      );
    }
  }

  @override
  void dispose() {
    _name.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (_saving || _text.picked == 0) return;
    setState(() => _saving = true);
    final strings = InboxStrings.of(context);
    final chosen = _text.lines.where((l) => l.isSong).toList();
    final tracks = [
      for (final s in chosen) InboxPlaylistTrack(title: s.title!, artists: [?s.artist]),
    ];
    final name = _name.text.trim().isEmpty ? (_list.title ?? strings.kindPlaylist) : _name.text.trim();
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
    return PushedPageGround(
      color: colors.surface,
      child: Scaffold(
        appBar: AppBar(title: Text(strings.textListTitle)),
        body: CustomScrollView(
          slivers: [
            SliverPadding(
              padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
              sliver: SliverToBoxAdapter(
                child: TextField(
                  controller: _name,
                  decoration: InputDecoration(labelText: strings.textListName),
                ),
              ),
            ),
            InboxTextLines(text: _text, padding: 16, onChange: (text) => setState(() => _text = text)),
            const SliverToBoxAdapter(child: SizedBox(height: 120)),
          ],
        ),
        floatingActionButtonLocation: FloatingActionButtonLocation.centerFloat,
        floatingActionButton: FloatingActionButton.extended(
          onPressed: _text.picked == 0 || _saving ? null : () => unawaited(_save()),
          icon: const Icon(YoinSymbols.watchLater),
          label: Text(strings.textListSave(_text.picked)),
        ),
      ),
    );
  }
}
