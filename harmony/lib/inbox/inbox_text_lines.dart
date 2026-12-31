/// A text split into songs, line by line, and put right by hand (Android
/// ui/inbox/InboxTextList.kt). Two ways lead here: pasted or shared text that is
/// a song list, and the sign of a text that came back to an opened picture
/// (YOI-226: its songs are on the list already, and follow what is changed here).
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/inbox/image/copied_things.dart';
import '../data/inbox/image/word_tiles.dart';
import '../data/inbox/text_song_list.dart';
import '../home/widgets/spring_height.dart';
import '../theme/tokens.dart';
import '../ui/component/cookie_tick.dart';
import '../ui/component/expressive_segment_chip.dart';
import 'inbox_strings.dart';

/// How the lines are read, what that came to, and the lines: as slivers, under whatever the page has over them.
class InboxTextLines extends StatefulWidget {
  const InboxTextLines({super.key, required this.text, required this.onChange, this.padding = 24});

  final CopiedText text;

  /// The text as it is now: a line left out, turned round, joined or cut, or all of it split another way.
  final ValueChanged<CopiedText> onChange;

  /// At the page's sides.
  final double padding;

  @override
  State<InboxTextLines> createState() => _InboxTextLinesState();
}

class _InboxTextLinesState extends State<InboxTextLines> {
  /// The line whose tools are out.
  int? _open;

  void _change(CopiedText text, {bool close = false}) {
    if (close) _open = null;
    widget.onChange(text);
  }

  @override
  Widget build(BuildContext context) {
    final strings = InboxStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final type = Theme.of(context).textTheme;
    final text = widget.text;
    final pad = widget.padding;
    final same = <String, int>{};
    return SliverMainAxisGroup(
      slivers: [
        SliverToBoxAdapter(
          child: SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            padding: EdgeInsets.symmetric(horizontal: pad),
            child: Row(
              children: [
                for (final (i, rule) in TextSongRule.values.indexed) ...[
                  if (i > 0) const SizedBox(width: LibraryTokens.chipGap),
                  ExpressiveSegmentChip(
                    label: switch (rule) {
                      TextSongRule.auto => strings.textListRuleAuto,
                      TextSongRule.titleFirst => strings.textListRuleTitle,
                      TextSongRule.artistFirst => strings.textListRuleArtist,
                      TextSongRule.wholeLine => strings.textListRuleLine,
                    },
                    selected: rule == text.rule,
                    onTap: () => _change(text.by(rule), close: true),
                  ),
                ],
              ],
            ),
          ),
        ),
        SliverToBoxAdapter(
          child: Padding(
            padding: EdgeInsetsDirectional.fromSTEB(pad, 4, pad / 2, 0),
            child: ConstrainedBox(
              constraints: const BoxConstraints(minHeight: 48),
              // With large letters the key goes under the count.
              child: Wrap(
                alignment: WrapAlignment.spaceBetween,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  Text(
                    strings.textListPicked(text.picked, text.lines.where((l) => l.title != null).length),
                    style: type.labelLarge?.copyWith(color: colors.onSurfaceVariant),
                  ),
                  if (text.lines.any((l) => l.artist != null))
                    TextButton(onPressed: () => _change(text.swapped()), child: Text(strings.textListSwapAll)),
                ],
              ),
            ),
          ),
        ),
        SliverList.list(
          children: [
            for (final (i, line) in text.lines.indexed)
              _TextLine(
                key: ValueKey('${line.text}#${same.update(line.text, (n) => n + 1, ifAbsent: () => 0)}'),
                line: line,
                padding: pad,
                open: _open == i,
                last: i == text.lines.length - 1,
                onOpen: () => setState(() => _open = _open == i ? null : i),
                onToggle: () => _change(text.toggled(i)),
                onSwap: () => _change(text.swappedAt(i)),
                onJoin: () => _change(text.joined(i)),
                onCut: (at) => _change(text.cut(i, at), close: true),
              ),
          ],
        ),
      ],
    );
  }
}

/// One line as it was copied, over what it was taken for. A tap opens it: it can go with the next one, or be cut in two at
/// one of its words.
class _TextLine extends StatelessWidget {
  const _TextLine({
    super.key,
    required this.line,
    required this.padding,
    required this.open,
    required this.last,
    required this.onOpen,
    required this.onToggle,
    required this.onSwap,
    required this.onJoin,
    required this.onCut,
  });

  final CopiedLine line;
  final double padding;
  final bool open;
  final bool last;
  final VoidCallback onOpen;
  final VoidCallback onToggle;
  final VoidCallback onSwap;
  final VoidCallback onJoin;
  final ValueChanged<int> onCut;

  @override
  Widget build(BuildContext context) {
    final strings = InboxStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final type = Theme.of(context).textTheme;
    final title = line.title;
    final faded = line.isSong ? 1.0 : .5;
    return SpringHeight(
      heightKey: open,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Padding(
            padding: EdgeInsetsDirectional.only(start: padding / 2, end: padding / 3),
            child: Row(
              children: [
                CookieTick(checked: line.isSong, onChanged: (_) => onToggle(), label: title ?? line.text),
                const SizedBox(width: 4),
                Expanded(
                  child: Semantics(
                    button: true,
                    expanded: open,
                    onTapHint: strings.textListEdit,
                    child: InkWell(
                      borderRadius: BorderRadius.circular(16),
                      onTap: onOpen,
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(minHeight: 48),
                        child: Padding(
                          padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 8),
                          child: Column(
                            mainAxisAlignment: MainAxisAlignment.center,
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              if (title == null || line.text.trim() != title)
                                Text(
                                  line.text,
                                  maxLines: open ? 6 : 2,
                                  overflow: TextOverflow.ellipsis,
                                  style: type.bodySmall?.copyWith(color: colors.onSurfaceVariant),
                                ),
                              if (title != null) ...[
                                Text(
                                  title,
                                  maxLines: 2,
                                  overflow: TextOverflow.ellipsis,
                                  style: type.bodyLarge?.copyWith(color: colors.onSurface.withValues(alpha: faded)),
                                ),
                                Text(
                                  line.artist ?? strings.textListNoArtist,
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: type.bodyMedium?.copyWith(
                                    color: colors.onSurfaceVariant.withValues(alpha: faded),
                                  ),
                                ),
                              ],
                            ],
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
                if (line.artist != null)
                  IconButton(
                    tooltip: strings.textListSwap,
                    icon: const Icon(YoinSymbols.unfoldMore, size: 20),
                    onPressed: onSwap,
                  ),
              ],
            ),
          ),
          if (open) _LineTools(line: line, last: last, padding: padding, onJoin: onJoin, onCut: onCut),
        ],
      ),
    );
  }
}

/// An open line's: the words it can be cut before, and the way to join the next one to it.
class _LineTools extends StatelessWidget {
  const _LineTools({
    required this.line,
    required this.last,
    required this.padding,
    required this.onJoin,
    required this.onCut,
  });

  final CopiedLine line;
  final bool last;
  final double padding;
  final VoidCallback onJoin;
  final ValueChanged<int> onCut;

  @override
  Widget build(BuildContext context) {
    final strings = InboxStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final type = Theme.of(context).textTheme;
    final words = WordTiles.words(line.text);
    return Padding(
      padding: EdgeInsetsDirectional.fromSTEB(padding / 2 + 52, 0, padding, 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (words.length > 1) ...[
            Text(strings.textListCut, style: type.labelLarge?.copyWith(color: colors.onSurfaceVariant)),
            const SizedBox(height: 4),
            Wrap(
              spacing: 4,
              children: [
                for (final word in words.skip(1))
                  Semantics(
                    button: true,
                    label: '${strings.textListCut} ${word.text}',
                    excludeSemantics: true,
                    onTap: () => onCut(word.start),
                    child: InkWell(
                      borderRadius: BorderRadius.circular(12),
                      onTap: () => onCut(word.start),
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(minHeight: 48),
                        child: Center(
                          widthFactor: 1,
                          child: Container(
                            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                            decoration: BoxDecoration(
                              color: colors.surfaceContainerHighest,
                              borderRadius: BorderRadius.circular(12),
                            ),
                            child: Text(word.text, style: type.bodyMedium?.copyWith(color: colors.onSurface)),
                          ),
                        ),
                      ),
                    ),
                  ),
              ],
            ),
          ],
          if (!last) TextButton(onPressed: onJoin, child: Text(strings.textListJoin)),
        ],
      ),
    );
  }
}

/// The lines of a text in a sheet over the page they came back to: [text] as it is now, [onSave] what is ticked goes on
/// the list. [title] and [saveLabel] are the page's.
class InboxTextSheet extends StatelessWidget {
  const InboxTextSheet({
    super.key,
    required this.title,
    required this.saveLabel,
    required this.text,
    required this.onChange,
    required this.onSave,
  });

  final String title;
  final String saveLabel;
  final CopiedText text;
  final ValueChanged<CopiedText> onChange;
  final FutureOr<void> Function() onSave;

  @override
  Widget build(BuildContext context) => SafeArea(
    top: false,
    child: Padding(
      padding: const EdgeInsets.only(bottom: 16),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(24, 0, 24, 12),
            child: Text(title, style: Theme.of(context).textTheme.titleLarge),
          ),
          Flexible(
            child: CustomScrollView(
              shrinkWrap: true,
              slivers: [InboxTextLines(text: text, onChange: onChange)],
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(24, 12, 24, 0),
            child: FilledButton(
              style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(56)),
              // None is an answer too: the text goes.
              onPressed: onSave,
              child: Text(saveLabel),
            ),
          ),
        ],
      ),
    ),
  );
}
