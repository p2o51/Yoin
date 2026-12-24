/// The Inbox in Library's place (Android ui/inbox/InboxPane.kt; docs/design.md
/// › Inbox): newest first, each row with its cover on its shape (a song
/// round, an album or playlist a rounded square), title, byline and the tiny
/// origin · age line, then a glyph per account that found it. A tap opens
/// the per-account lines (found + 加入, 已在资料库, 未找到 tap to search again,
/// 正在搜索…) and, for an entry with audio of its own, 播原件 / 改名 / 打开原链接.
/// 加入资料库 by the row's button or a pull toward the start; 归档 by a pull
/// toward the end (38 % or a fling) with Undo. The footnote `7/10` opens the
/// capacity page. YOI-97's scrapbook: the drop area on top (什么都可以丢进来)
/// in place of the "+" (its 粘贴 the system Paste button: a picture kept, else
/// the text into the sheet), each day's entries as pieces in lanes (Android's
/// staggered grid): screenshots and photos taped down with their found songs
/// stuck on them, songs and albums as stickers that open into their full row.
library;

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../app/providers.dart';
import '../data/inbox/inbox_coordinator.dart';
import '../data/inbox/inbox_models.dart';
import '../data/inbox/inbox_playlist_matcher.dart';
import '../data/inbox/inbox_providers.dart';
import '../data/inbox/inbox_temporary.dart';
import '../data/profile/profile.dart';
import '../openin/open_in_strings.dart';
import '../platform/browser/url_opener.dart';
import '../detail/playlist_row_presence.dart';
import '../settings/account_identity.dart';
import '../settings/settings_components.dart' show SpringReveal;
import '../library/library_views.dart';
import '../theme/motion.dart';
import '../ui/component/media_artwork.dart';
import '../ui/component/spring_placement.dart';
import '../ui/navigation/yoin_push_route.dart';
import '../data/inbox/image/inbox_image_models.dart';
import '../data/source/music_source.dart';
import '../platform/inbox/inbox_host.dart';
import '../platform/openin/open_in_host.dart' show InboxPaste;
import 'image/inbox_image_keep.dart';
import 'image/inbox_image_page.dart';
import 'image/inbox_image_strings.dart';
import 'image/inbox_scrapbook.dart';
import 'inbox_actions.dart';
import 'inbox_add_sheet.dart';
import 'inbox_capacity_page.dart';
import 'inbox_playlist_page.dart';
import 'inbox_strings.dart';
import 'inbox_texts.dart';

/// Whether Library's row has the Inbox chip at all (the Library tip's demo, about the views, leaves it out).
final libraryInboxChipProvider = Provider<bool>((ref) => true);

/// Whether Library shows the Inbox (its first chip on).
final libraryInboxOnProvider = NotifierProvider<LibraryInboxOn, bool>(LibraryInboxOn.new);

class LibraryInboxOn extends Notifier<bool> {
  @override
  bool build() => false;

  void set(bool on) => state = on;
}

/// The kind picked in the Inbox chip's split pill (YOI-92); null = every kind. Kept for the session.
final libraryInboxKindProvider = NotifierProvider<LibraryInboxKind, InboxKind?>(LibraryInboxKind.new);

class LibraryInboxKind extends Notifier<InboxKind?> {
  @override
  InboxKind? build() => null;

  void set(InboxKind? kind) => state = kind;
}

/// The Inbox's kinds its split pill offers (Android inboxKindsOffered): those its entries (listed or archived)
/// are, in the kinds' order, while two or more.
List<InboxKind> inboxKindsOffered(Iterable<InboxKind> kinds) {
  final held = {...kinds};
  final offered = [
    for (final k in InboxKind.values)
      if (held.contains(k)) k,
  ];
  return offered.length >= 2 ? offered : const [];
}

/// The kind in force: the one picked while the Inbox still holds it, else every kind (null).
InboxKind? inboxKindShown(WidgetRef ref) {
  final repository = ref.watch(inboxRepositoryProvider);
  final kind = ref.watch(libraryInboxKindProvider);
  if (kind == null) return null;
  final offered = inboxKindsOffered([
    for (final i in repository.items) i.entry.kind,
    for (final e in repository.archived) e.kind,
  ]);
  return offered.contains(kind) ? kind : null;
}

/// The listener's accounts for the rows' lines, the one in use first; again when the account changes.
final inboxProfilesProvider = FutureProvider<(List<Profile>, String?)>((ref) async {
  await ref.watch(activeSourceProvider.future);
  final accounts = ref.watch(inboxAccountsProvider);
  return (await accounts.profiles(), await accounts.activeProfileId());
});

/// The Inbox chip's state: whether the free Inbox is full (its red mark).
final inboxFullProvider = Provider<bool>((ref) {
  ref.watch(inboxRevisionProvider);
  final repository = ref.watch(inboxRepositoryProvider);
  final limit = repository.limit;
  return limit != null && repository.items.length >= limit;
});

void openInboxCapacity(BuildContext context) =>
    Navigator.of(context).push(YoinPushRoute<void>(builder: (_) => const InboxCapacityPage()));

class InboxPane extends ConsumerStatefulWidget {
  const InboxPane({super.key, this.now});

  /// The clock the ages are read against (tests pin it).
  final DateTime Function()? now;

  @override
  ConsumerState<InboxPane> createState() => _InboxPaneState();
}

class _InboxPaneState extends ConsumerState<InboxPane> {
  final _scroll = ScrollController();

  /// The unlimited Inbox's 已归档 opened, by its header or the tools line.
  bool _archiveOpen = false;

  /// How often each entry has come back to the list (Undo), and the ones in it now: one that comes back is built anew,
  /// even while its day is still folding away. The one that left was swiped off.
  final _returns = <String, int>{};
  Set<String> _listed = const {};

  /// The sticker opened as its full row (one at a time, as on Android).
  String? _openedId;

  /// The days, the empty page's words and the foot, folding and fading as they come and go.
  late final _blocks = RowPresenceBook(
    onChanged: () {
      if (mounted) setState(() {});
    },
  );

  /// The tools line's 已归档: the archive opens and the list goes to its end, where it is.
  void _showArchive() {
    setState(() => _archiveOpen = true);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || !_scroll.hasClients) return;
      final reduce = MediaQuery.maybeDisableAnimationsOf(context) ?? false;
      final end = _scroll.position.maxScrollExtent;
      reduce
          ? _scroll.jumpTo(end)
          : _scroll.animateTo(end, duration: const Duration(milliseconds: 400), curve: Curves.easeOutCubic);
    });
  }

  @override
  void dispose() {
    _scroll.dispose();
    super.dispose();
  }

  @override
  void initState() {
    super.initState();
    // Opening the Inbox reads links kept unread and looks in accounts added since.
    unawaited(
      Future(() async {
        if (!mounted) return;
        try {
          await ref.read(shareToInboxProvider).enrichPending();
          if (!mounted) return;
          ref.read(inboxCoordinatorProvider).matchAllMissing();
          await ref.read(inboxPlaylistMatcherProvider).enqueueMissing();
        } catch (_) {
          // Tried again next time the Inbox opens.
        }
      }),
    );
  }

  @override
  Widget build(BuildContext context) {
    ref.watch(inboxRevisionProvider);
    final strings = InboxStrings.of(context);
    final repository = ref.watch(inboxRepositoryProvider);
    final allItems = repository.items;
    final limit = repository.limit;
    final allArchived = repository.archived;
    // The kind picked in the chip's split pill (YOI-92): the rows and the archive narrowed to it; the footnote
    // still counts every row.
    final kind = inboxKindShown(ref);
    final items = kind == null
        ? allItems
        : [
            for (final i in allItems)
              if (i.entry.kind == kind) i,
          ];
    final archived = kind == null
        ? allArchived
        : [
            for (final e in allArchived)
              if (e.kind == kind) e,
          ];
    final listed = {for (final i in items) i.entry.id};
    for (final id in listed.difference(_listed)) {
      _returns[id] = (_returns[id] ?? -1) + 1;
    }
    _listed = listed;
    final profiles = ref.watch(inboxProfilesProvider).value ?? (const <Profile>[], null);
    final now = (widget.now ?? DateTime.now)().millisecondsSinceEpoch;
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    // Clear of the shell's bottom group, as the collection's own end and its New playlist button are.
    final bottom = libraryBottomPadding(context);
    final images = repository.listedImages;
    final source = ref.watch(activeSourceProvider).value;
    final host = ref.watch(inboxHostProvider);
    final imageStrings = InboxImageStrings.of(context);
    final today = DateTime.fromMillisecondsSinceEpoch(now);
    // 什么都可以丢进来 (YOI-97): the way in, on top, in place of the "+".
    final drop = Padding(
      padding: const EdgeInsets.fromLTRB(16, 8, 16, 4),
      child: InboxDropArea(
        onPaste: () => showInboxAddSheet(context),
        onPick: host.canPickImages ? () => unawaited(pickInboxImages(ref, context)) : null,
        onMore: () => showInboxAddSheet(context),
        onPasted: (paste) => unawaited(_pasted(paste)),
      ),
    );
    final empty = allItems.isEmpty && allArchived.isEmpty;
    PresenceRow block(String key, Widget child) =>
        PresenceRow(ValueKey('inbox-block-$key'), SpringPlaced(key: ValueKey('inbox-placed-$key'), child: child));
    final blocks = [
      if (empty)
        block(
          'empty',
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              const SizedBox(height: 72),
              Icon(YoinSymbols.watchLater, size: 40, color: colors.onSurfaceVariant),
              const SizedBox(height: 16),
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 32),
                child: Text(
                  strings.empty,
                  textAlign: TextAlign.center,
                  style: text.bodyLarge?.copyWith(color: colors.onSurfaceVariant),
                ),
              ),
            ],
          ),
        ),
      // Each day a loose collage under its header (YOI-97's scrapbook): pictures as taped pieces, two to a
      // line; songs, albums and the rest as their rows.
      for (final day in inboxDays(items))
        block(
          'day-${day.day.millisecondsSinceEpoch}',
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              InboxDayHeader(
                key: ValueKey('inbox-day-${day.day.millisecondsSinceEpoch}'),
                label: inboxDayLabel(imageStrings, day.day, today),
                count: day.items.length,
              ),
              _dayLanes(day.items, images, profiles, now, source),
            ],
          ),
        ),
      if (limit != null)
        block(
          'footnote',
          Center(
            child: _Footnote(count: allItems.length, limit: limit),
          ),
        ),
      if (archived.isNotEmpty)
        block(
          'archived',
          _ArchivedSection(
            entries: archived,
            open: _archiveOpen,
            onToggle: () => setState(() => _archiveOpen = !_archiveOpen),
          ),
        ),
    ];
    // What stays travels to its new place as pieces open, close, come and go (Android's animateItem). One list,
    // the empty page included: the drop area and its Paste button stay put.
    return SpringPlacement(
      orderKey: (_openedId, [for (final i in items) i.entry.id].join('|')),
      child: ListView(
        controller: _scroll,
        // Pull to refresh still reaches an empty one.
        physics: const AlwaysScrollableScrollPhysics(),
        padding: EdgeInsets.only(bottom: bottom + (empty ? 24 : 88)),
        children: [
          // The tools line every view of Library has under its chips (YOI-92): the Inbox's is its archive.
          SpringReveal(
            key: const ValueKey('inbox-tools'),
            visible: archived.isNotEmpty,
            child: _ToolsRow(label: strings.archived, onTap: _showArchive),
          ),
          KeyedSubtree(key: const ValueKey('inbox-drop'), child: drop),
          ..._blocks.layOut(blocks),
        ],
      ),
    );
  }

  /// A day's entries as the scrapbook's pieces in lanes (Android's staggered grid): pictures taped down, songs,
  /// albums and the rest as stickers; the one opened spans the lanes as its full row, the lanes going on under it.
  Widget _dayLanes(
    List<InboxItem> items,
    Map<String, InboxImage> images,
    (List<Profile>, String?) profiles,
    int now,
    MusicSource? source,
  ) {
    final pieces = <Widget>[];
    final fullLine = <Key>{};
    for (final (index, item) in items.indexed) {
      final id = item.entry.id;
      // Pieces tuck under the one above, never the first two of a day (they sit under the header).
      final first = index < 2;
      final image = item.entry.kind == InboxKind.image ? images[id] : null;
      final opened = image == null && id == _openedId;
      if (opened) fullLine.add(ValueKey(id));
      final piece = image != null
          ? InboxImagePiece(
              entry: item.entry,
              image: image,
              nowMs: now,
              activeProfileId: profiles.$2,
              source: source,
              first: first,
              onOpen: () => openInboxImage(context, id),
              onArchive: () => unawaited(InboxActions.of(context, ref).archive(context, id)),
            )
          : InboxRow(
              item: item,
              profiles: profiles.$1,
              activeProfileId: profiles.$2,
              nowMs: now,
              sticker: true,
              first: first,
              open: opened,
              onToggle: () => setState(() => _openedId = _openedId == id ? null : id),
            );
      pieces.add(
        KeyedSubtree(
          key: ValueKey(id),
          child: KeyedSubtree(key: ValueKey(_returns[id]), child: piece),
        ),
      );
    }
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 10),
      child: ScrapLanes(fullLine: fullLine, children: pieces),
    );
  }

  /// What the drop area's system Paste button read: pictures kept (their receipt), else the text into the sheet.
  Future<void> _pasted(InboxPaste paste) async {
    if (paste.images.isNotEmpty) {
      final result = await keepInboxImages(ref.read(inboxImagesProvider), paste.images, origin: InboxOrigin.pasted);
      if (mounted) showImagesKept(ref, context, result);
      return;
    }
    if (mounted) await showInboxAddSheet(context, text: paste.text);
  }
}

class _Footnote extends StatelessWidget {
  const _Footnote({required this.count, required this.limit});

  final int count;
  final int limit;

  @override
  Widget build(BuildContext context) {
    final strings = InboxStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final style = Theme.of(context).textTheme.labelSmall?.copyWith(color: colors.onSurfaceVariant);
    return Padding(
      padding: const EdgeInsets.fromLTRB(24, 16, 24, 8),
      child: Column(
        children: [
          Semantics(
            label: strings.footnoteCountCd(count, limit),
            excludeSemantics: true,
            child: Text('$count/$limit', style: style),
          ),
          TextButton(
            onPressed: () => openInboxCapacity(context),
            child: Text(strings.footnoteLearn, style: style?.copyWith(decoration: TextDecoration.underline)),
          ),
        ],
      ),
    );
  }
}

/// Android InboxToolsRow: 已归档 at the line's end, in the order's look; it opens the archive and goes to it.
class _ToolsRow extends StatelessWidget {
  const _ToolsRow({required this.label, required this.onTap});

  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final style = Theme.of(context).textTheme.labelLarge?.copyWith(color: colors.onSurface);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 8),
      child: Align(
        alignment: AlignmentDirectional.centerEnd,
        child: TextButton(
          onPressed: onTap,
          style: TextButton.styleFrom(minimumSize: const Size(0, 48)),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Text(label, style: style),
              const SizedBox(width: 6),
              Icon(YoinSymbols.folder, size: 18, color: colors.onSurfaceVariant),
            ],
          ),
        ),
      ),
    );
  }
}

/// The unlimited Inbox's folded 已归档 section: each back to the list by a tap.
class _ArchivedSection extends ConsumerWidget {
  const _ArchivedSection({required this.entries, required this.open, required this.onToggle});

  final List<InboxEntry> entries;
  final bool open;
  final VoidCallback onToggle;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = InboxStrings.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        ListTile(
          title: Text('${strings.archived} (${entries.length})'),
          trailing: Icon(open ? YoinSymbols.chevronUp : YoinSymbols.chevronDown),
          onTap: onToggle,
        ),
        AnimatedSize(
          duration: const Duration(milliseconds: 250),
          child: open
              ? Column(
                  children: [
                    for (final e in entries)
                      ListTile(
                        title: Text(
                          e.kind == InboxKind.image ? strings.kindImage : e.title,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                        ),
                        subtitle: Text(e.artist, maxLines: 1, overflow: TextOverflow.ellipsis),
                        trailing: TextButton(
                          onPressed: () => unawaited(ref.read(inboxCoordinatorProvider).unarchive(e.id)),
                          child: Text(strings.unarchive),
                        ),
                      ),
                  ],
                )
              : const SizedBox(width: double.infinity),
        ),
      ],
    );
  }
}

/// One entry: the row, its pull to add or archive, and its opened lines.
class InboxRow extends ConsumerStatefulWidget {
  const InboxRow({
    super.key,
    required this.item,
    required this.profiles,
    required this.activeProfileId,
    required this.nowMs,
    this.sticker = false,
    this.first = false,
    this.open,
    this.onToggle,
  });

  final InboxItem item;
  final List<Profile> profiles;
  final String? activeProfileId;
  final int nowMs;

  /// The scrapbook's piece (YOI-97, Android InboxSongSticker): the cover on its shape, a small label under it; a
  /// tap opens it as the full row across the lanes ([open], [onToggle] kept by the list).
  final bool sticker;

  /// One of its day's first two pieces (a sticker tucks under nothing).
  final bool first;

  /// Opened, when the list keeps it (with [onToggle]); else the row keeps its own.
  final bool? open;
  final VoidCallback? onToggle;

  @override
  ConsumerState<InboxRow> createState() => _InboxRowState();
}

class _InboxRowState extends ConsumerState<InboxRow> with TickerProviderStateMixin {
  late final SpringValue _dx = SpringValue(vsync: this, initial: 0, spring: YoinSprings.fastSpatial);
  bool _open = false;
  double _width = 1;
  bool _passed = false;

  /// Sliding off to be archived: what archives it, until it is off.
  VoidCallback? _archive;
  bool _archiving = false;

  static const _threshold = 0.38;
  static const _flingVelocity = 900.0;

  /// Far enough off to archive it, before the spring has quite settled (Android FoldStartFraction).
  static const _offFraction = 0.97;

  InboxEntry get _entry => widget.item.entry;

  bool get _isOpen => widget.onToggle != null ? (widget.open ?? false) : _open;

  void _toggle() {
    if (widget.onToggle case final onToggle?) {
      onToggle();
    } else {
      setState(() => _open = !_open);
    }
  }

  InboxMatch? get _activeMatch => widget.activeProfileId == null ? null : widget.item.matches[widget.activeProfileId];

  /// 加入资料库 can be done from the row: found in the account in use, not there yet.
  bool get _canAdd {
    final m = _activeMatch;
    return _entry.matchable && m != null && m.found && !m.inLibrary;
  }

  @override
  void initState() {
    super.initState();
    _dx.animation.addListener(() {
      if (_archive != null && _dx.value.abs() >= _width * _offFraction) _commitArchive();
    });
  }

  @override
  void dispose() {
    // Left mid-slide: still archived, once the tree has settled.
    if (_archive case final archive?) scheduleMicrotask(archive);
    _dx.dispose();
    super.dispose();
  }

  /// 归档: the row slides off toward the end from where it is, then leaves the list (Android InboxSwipeState.commit).
  void _slideOffAndArchive() {
    if (_archiving) return;
    _archiving = true;
    // Kept apart from the State: the row may be gone by the time it is archived.
    final context = this.context;
    final actions = InboxActions.of(context, ref);
    final repository = ref.read(inboxRepositoryProvider);
    final id = _entry.id;
    _archive = () => unawaited(
      actions.archive(context, id).whenComplete(() {
        // Still listed (the write failed): the row comes back.
        if (!mounted || !(repository.entry(id)?.listed ?? false)) return;
        _archiving = false;
        _dx.animateTo(0);
      }),
    );
    if (MediaQuery.maybeDisableAnimationsOf(context) ?? false) return _commitArchive();
    // Pulled all the way off already: the spring has nowhere to go.
    if (_dx.value.abs() >= _width * _offFraction) return _commitArchive();
    _dx.animateTo(Directionality.of(context) == TextDirection.rtl ? -_width : _width);
  }

  void _commitArchive() {
    final archive = _archive;
    _archive = null;
    archive?.call();
  }

  void _onUpdate(DragUpdateDetails d) {
    if (_archiving) return;
    final next = (_dx.value + d.delta.dx).clamp(_canAdd ? -_width : -_width * 0.12, _width);
    _dx.snapTo(next);
    final passed = next.abs() > _width * _threshold;
    if (passed != _passed) setState(() => _passed = passed);
  }

  void _onEnd(DragEndDetails d) {
    if (_archiving) return;
    final v = d.primaryVelocity ?? 0;
    final dx = _dx.value;
    final rtl = Directionality.of(context) == TextDirection.rtl;
    // Toward the end (archive) is right in LTR, left in RTL; toward the start (add) the other way.
    final towardEnd = rtl ? -dx : dx;
    final velocityEnd = rtl ? -v : v;
    _passed = false;
    if (towardEnd > _width * _threshold || velocityEnd > _flingVelocity) {
      _slideOffAndArchive();
    } else if (_canAdd && (towardEnd < -_width * _threshold || velocityEnd < -_flingVelocity)) {
      _dx.animateTo(rtl ? _width : -_width);
      unawaited(
        InboxActions.of(context, ref).addToLibrary(_entry.id).then((ok) {
          if (!ok && mounted) _dx.animateTo(0);
        }),
      );
    } else {
      _dx.animateTo(0);
    }
    setState(() {});
  }

  @override
  Widget build(BuildContext context) {
    final strings = InboxStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    return LayoutBuilder(
      builder: (context, constraints) {
        _width = constraints.maxWidth;
        return Semantics(
          customSemanticsActions: {
            CustomSemanticsAction(label: strings.archive): _slideOffAndArchive,
            if (_canAdd)
              CustomSemanticsAction(label: strings.addToLibrary): () =>
                  unawaited(InboxActions.of(context, ref).addToLibrary(_entry.id)),
          },
          child: GestureDetector(
            behavior: HitTestBehavior.translucent,
            onHorizontalDragUpdate: _onUpdate,
            onHorizontalDragEnd: _onEnd,
            child: AnimatedBuilder(
              animation: _dx.animation,
              builder: (context, child) {
                final dx = _dx.value;
                return Stack(
                  children: [
                    if (dx != 0)
                      Positioned.fill(
                        child: _SwipeBackdrop(
                          archive: dx > 0,
                          passed: dx.abs() > _width * _threshold,
                          label: dx > 0 ? strings.archive : strings.addToLibrary,
                        ),
                      ),
                    Transform.translate(offset: Offset(dx, 0), child: child),
                  ],
                );
              },
              child: widget.sticker && !_isOpen
                  ? _sticker(context, strings)
                  : _framed(
                      context,
                      Material(
                        color: colors.surface.withValues(alpha: 0),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            InkWell(onTap: _toggle, child: _mainLine(context, strings)),
                            AnimatedSize(
                              duration: const Duration(milliseconds: 260),
                              curve: Curves.easeOutCubic,
                              alignment: Alignment.topCenter,
                              child: _isOpen
                                  ? _OpenedLines(row: widget, onArchive: _slideOffAndArchive)
                                  : const SizedBox(width: double.infinity),
                            ),
                          ],
                        ),
                      ),
                    ),
            ),
          ),
        );
      },
    );
  }

  /// A sticker opened spans the lanes as the full row, on a card (Android: inset, surfaceContainerLow).
  Widget _framed(BuildContext context, Widget row) {
    if (!widget.sticker) return row;
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 8),
      child: ClipRRect(
        borderRadius: BorderRadius.circular(24),
        child: ColoredBox(color: Theme.of(context).colorScheme.surfaceContainerLow, child: row),
      ),
    );
  }

  /// The row's words: its title, byline, the origin · age line, and whether its own audio plays.
  ({String title, String byline, String meta, bool playable}) _facts(InboxStrings strings) {
    final openIn = OpenInStrings.of(context);
    final repository = ref.read(inboxRepositoryProvider);
    final entry = _entry;
    final original = repository.original(entry.id);
    final playable = original != null && InboxTemporaryTracks.playable(original);
    final pendingName = inboxServiceName(openIn, entry.originService);
    final title = entry.pending ? openIn.linkShared(pendingName.isEmpty ? 'Yoin' : pendingName) : entry.title;
    final byline = switch (entry.kind) {
      _ when entry.pending => strings.shareMatchLater,
      InboxKind.playlist => [strings.kindPlaylist, if (entry.artist.isNotEmpty) entry.artist].join(' · '),
      InboxKind.artist => strings.kindArtist,
      InboxKind.album => [strings.kindAlbum, if (entry.artist.isNotEmpty) entry.artist].join(' · '),
      InboxKind.song => entry.artist,
      InboxKind.image => strings.kindImage,
    };
    final meta = [
      inboxOriginLabel(strings, openIn, entry),
      if (original != null) original.expired ? strings.originalExpired : strings.originalPlays,
      inboxAge(strings, entry.listedAt, widget.nowMs),
    ].join(' · ');
    return (title: title, byline: byline, meta: meta, playable: playable);
  }

  /// The entry's cover; a playlist without artwork wears the letter cover of [title], the row's own.
  Widget _cover(String title, {required double radius, required int decodeWidth}) => MediaArtwork(
    url: _entry.artworkUrl,
    fallbackIcon: switch (_entry.kind) {
      InboxKind.song => YoinSymbols.musicNote,
      InboxKind.album => YoinSymbols.album,
      InboxKind.playlist => YoinSymbols.playlist,
      InboxKind.artist => YoinSymbols.artist,
      InboxKind.image => YoinSymbols.image,
    },
    letterName: _entry.kind == InboxKind.playlist ? title : null,
    circle: _entry.kind == InboxKind.song || _entry.kind == InboxKind.artist,
    radius: radius,
    decodeWidth: decodeWidth,
  );

  /// The glyphs of the accounts that found it.
  List<Widget> _glyphs(ColorScheme colors) => [
    for (final p in widget.profiles)
      if (widget.item.matches[p.id]?.found == true)
        Padding(
          padding: const EdgeInsetsDirectional.only(start: 6),
          child: ServiceGlyphIcon(
            ServiceIdentity.forProvider(p.provider).glyph,
            size: 12,
            color: colors.onSurfaceVariant,
          ),
        ),
  ];

  /// The scrapbook's sticker (Android InboxSongSticker): the cover on its shape (it plays the entry's own audio, else
  /// opens it), and a small label under it with the title, the byline, the origin · age line and the row's button.
  Widget _sticker(BuildContext context, InboxStrings strings) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final (:title, :byline, :meta, :playable) = _facts(strings);
    final lean = ScrapLean.of(_entry.id, first: widget.first);
    final cover = AspectRatio(aspectRatio: 1, child: _cover(title, radius: 20, decodeWidth: 256));
    return Transform.translate(
      offset: Offset(0, -lean.tuck),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(6, 12, 6, 8),
        child: Transform.rotate(
          angle: lean.tiltDegrees * math.pi / 180,
          child: Column(
            children: [
              FractionallySizedBox(
                widthFactor: 0.86,
                child: Semantics(
                  button: true,
                  label: playable ? strings.play : title,
                  child: GestureDetector(
                    onTap: playable ? () => unawaited(InboxActions.of(context, ref).playOriginal(_entry.id)) : _toggle,
                    child: playable
                        ? Stack(
                            alignment: Alignment.center,
                            children: [
                              cover,
                              DecoratedBox(
                                decoration: BoxDecoration(
                                  color: colors.scrim.withValues(alpha: 0.35),
                                  shape: BoxShape.circle,
                                ),
                                child: const Padding(
                                  padding: EdgeInsets.all(10),
                                  child: Icon(YoinSymbols.playFilled, size: 28, color: Colors.white),
                                ),
                              ),
                            ],
                          )
                        : cover,
                  ),
                ),
              ),
              const SizedBox(height: 6),
              Material(
                color: colors.surfaceContainerHigh,
                borderRadius: BorderRadius.circular(14),
                clipBehavior: Clip.antiAlias,
                child: InkWell(
                  onTap: _toggle,
                  child: Padding(
                    padding: const EdgeInsetsDirectional.fromSTEB(12, 8, 4, 4),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Padding(
                          padding: const EdgeInsetsDirectional.only(end: 8),
                          child: Text(title, maxLines: 2, overflow: TextOverflow.ellipsis, style: text.titleSmall),
                        ),
                        if (byline.isNotEmpty)
                          Text(
                            byline,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: text.bodySmall?.copyWith(color: colors.onSurfaceVariant),
                          ),
                        Row(
                          children: [
                            Expanded(
                              child: Row(
                                children: [
                                  Flexible(
                                    child: Text(
                                      meta,
                                      maxLines: 1,
                                      overflow: TextOverflow.ellipsis,
                                      style: text.labelSmall?.copyWith(color: colors.onSurfaceVariant),
                                    ),
                                  ),
                                  ..._glyphs(colors),
                                ],
                              ),
                            ),
                            _primaryAction(context, strings, _entry, playable, compact: true),
                          ],
                        ),
                      ],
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

  Widget _mainLine(BuildContext context, InboxStrings strings) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final entry = _entry;
    final (:title, :byline, :meta, :playable) = _facts(strings);
    final cover = SizedBox.square(dimension: 56, child: _cover(title, radius: 12, decodeWidth: 168));
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 8, 8, 8),
      child: Row(
        children: [
          if (playable)
            Semantics(
              button: true,
              label: strings.play,
              // An ink response of its own that draws nothing: it keeps the row's InkWell from lighting its square
              // under the cover while the cover is held (YOI-97: no square shadow under the cover).
              child: InkWell(
                onTap: () => unawaited(InboxActions.of(context, ref).playOriginal(entry.id)),
                customBorder: const CircleBorder(),
                splashFactory: NoSplash.splashFactory,
                overlayColor: const WidgetStatePropertyAll(Colors.transparent),
                child: Stack(
                  alignment: Alignment.center,
                  children: [
                    cover,
                    DecoratedBox(
                      decoration: BoxDecoration(color: colors.scrim.withValues(alpha: 0.35), shape: BoxShape.circle),
                      child: const Padding(
                        padding: EdgeInsets.all(6),
                        child: Icon(YoinSymbols.playFilled, size: 20, color: Colors.white),
                      ),
                    ),
                  ],
                ),
              ),
            )
          else
            cover,
          const SizedBox(width: 16),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(title, maxLines: 1, overflow: TextOverflow.ellipsis, style: text.titleMedium),
                if (byline.isNotEmpty)
                  Text(
                    byline,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: text.bodyMedium?.copyWith(color: colors.onSurfaceVariant),
                  ),
                const SizedBox(height: 2),
                Row(
                  children: [
                    Flexible(
                      child: Text(
                        meta,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: text.labelSmall?.copyWith(color: colors.onSurfaceVariant),
                      ),
                    ),
                    ..._glyphs(colors),
                  ],
                ),
              ],
            ),
          ),
          const SizedBox(width: 8),
          _primaryAction(context, strings, entry, playable),
        ],
      ),
    );
  }

  /// One primary button: 加入资料库, else the songs page, else the link opened.
  Widget _primaryAction(
    BuildContext context,
    InboxStrings strings,
    InboxEntry entry,
    bool playable, {
    bool compact = false,
  }) {
    if (_canAdd) {
      return ValueListenableBuilder<Set<String>>(
        valueListenable: ref.read(inboxCoordinatorProvider).adding,
        builder: (context, adding, _) => IconButton.filledTonal(
          tooltip: strings.addToLibrary,
          onPressed: adding.contains(entry.id)
              ? null
              : () => unawaited(InboxActions.of(context, ref).addToLibrary(entry.id)),
          icon: const Icon(YoinSymbols.libraryAdd),
        ),
      );
    }
    if (entry.keepsSongs) {
      return IconButton(
        tooltip: strings.playlistView,
        onPressed: () => openInboxPlaylist(context, entry.id),
        icon: const Icon(YoinSymbols.chevronRight),
      );
    }
    if ((entry.kind == InboxKind.playlist || entry.kind == InboxKind.artist) &&
        entry.linkUrl != null &&
        !entry.pending) {
      return IconButton(
        tooltip: strings.openInYoin,
        onPressed: () => unawaited(InboxActions.of(context, ref).openLink(entry)),
        icon: const Icon(YoinSymbols.launch),
      );
    }
    final match = _activeMatch;
    if (match != null && match.found && match.inLibrary) {
      return Tooltip(message: strings.matchInLibrary, child: const Icon(YoinSymbols.libraryAdded));
    }
    return SizedBox(width: compact ? 0 : 48, height: compact ? 40 : null);
  }
}

class _SwipeBackdrop extends StatelessWidget {
  const _SwipeBackdrop({required this.archive, required this.passed, required this.label});

  final bool archive;
  final bool passed;
  final String label;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final fill = passed ? (archive ? colors.primary : colors.tertiary) : colors.surfaceContainerHighest;
    final ink = passed ? (archive ? colors.onPrimary : colors.onTertiary) : colors.onSurfaceVariant;
    return ColoredBox(
      color: colors.surfaceContainerLow,
      child: Align(
        alignment: archive ? AlignmentDirectional.centerStart : AlignmentDirectional.centerEnd,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 20),
          child: AnimatedContainer(
            duration: const Duration(milliseconds: 160),
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
            decoration: ShapeDecoration(color: fill, shape: const StadiumBorder()),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Icon(archive ? YoinSymbols.check : YoinSymbols.libraryAdd, size: 18, color: ink),
                const SizedBox(width: 6),
                Flexible(
                  child: Text(
                    label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: Theme.of(context).textTheme.labelLarge?.copyWith(color: ink),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// The opened row: the original first (播原件, 改名, 打开原链接), then each account's line.
class _OpenedLines extends ConsumerWidget {
  const _OpenedLines({required this.row, required this.onArchive});

  final InboxRow row;
  final VoidCallback onArchive;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = InboxStrings.of(context);
    final entry = row.item.entry;
    final repository = ref.read(inboxRepositoryProvider);
    final original = repository.original(entry.id);
    final actions = InboxActions.of(context, ref);
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    // The row's full width, not under its words only (YOI-97: it read as a sliver).
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 0, 16, 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (original != null) ...[
            Text(
              original.type == InboxOriginalType.navidromeShare ? strings.originalShareFrom : strings.originalFile,
              style: text.labelMedium?.copyWith(color: colors.onSurfaceVariant),
            ),
            Wrap(
              spacing: 8,
              children: [
                if (!original.expired)
                  ActionChip(
                    avatar: const Icon(YoinSymbols.playArrow, size: 18),
                    label: Text(strings.originalPlay),
                    onPressed: () => unawaited(actions.playOriginal(entry.id)),
                  ),
                if (original.type == InboxOriginalType.file || entry.title.trim().isEmpty)
                  ActionChip(
                    avatar: const Icon(YoinSymbols.edit, size: 18),
                    label: Text(strings.originalRename),
                    onPressed: () => unawaited(actions.rename(context, entry)),
                  ),
                if (original.pageUrl != null)
                  ActionChip(
                    avatar: const Icon(YoinSymbols.launch, size: 18),
                    label: Text(strings.originalOpenLink),
                    onPressed: () => unawaited(ref.read(urlOpenerProvider).open(Uri.parse(original.pageUrl!))),
                  ),
              ],
            ),
            const SizedBox(height: 8),
          ],
          if (entry.keepsSongs)
            _PlaylistLines(entryId: entry.id, profiles: row.profiles)
          else if (entry.matchable) ...[
            Text(
              original != null ? strings.originalDestinations : strings.matchesHeader,
              style: text.labelMedium?.copyWith(color: colors.onSurfaceVariant),
            ),
            for (final p in row.profiles) _AccountLine(entryId: entry.id, profile: p, match: row.item.matches[p.id]),
          ] else if (entry.linkUrl != null && !entry.pending)
            TextButton.icon(
              icon: const Icon(YoinSymbols.launch, size: 18),
              label: Text(strings.openInYoin),
              onPressed: () => unawaited(actions.openLink(entry)),
            ),
          TextButton.icon(
            icon: const Icon(YoinSymbols.check, size: 18),
            label: Text(strings.archive),
            onPressed: onArchive,
          ),
        ],
      ),
    );
  }
}

/// One account's line: found (+ 加入 / 已在资料库), 未找到 (tap to search again), or 正在搜索….
class _AccountLine extends ConsumerWidget {
  const _AccountLine({required this.entryId, required this.profile, required this.match});

  final String entryId;
  final Profile profile;
  final InboxMatch? match;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = InboxStrings.of(context);
    final coordinator = ref.read(inboxCoordinatorProvider);
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    return ValueListenableBuilder<Set<InboxSearchKey>>(
      valueListenable: coordinator.searching,
      builder: (context, searching, _) {
        final busy = searching.contains((entryId: entryId, profileId: profile.id));
        final m = match;
        final String line;
        Widget? trailing;
        VoidCallback? onTap;
        if (busy || m == null) {
          line = strings.matchSearching;
        } else if (!m.found) {
          line = strings.matchNotFound;
          onTap = () => coordinator.research(entryId, profile.id);
        } else {
          line = [
            m.title ?? '',
            ?m.detail,
            if (m.trackCount != null) strings.matchTracks(m.trackCount!),
          ].where((s) => s.isNotEmpty).join(' · ');
          trailing = m.inLibrary
              ? Text(strings.matchInLibrary, style: text.labelMedium?.copyWith(color: colors.onSurfaceVariant))
              : TextButton(
                  onPressed: () =>
                      unawaited(InboxActions.of(context, ref).addToLibrary(entryId, profileId: profile.id)),
                  child: Text(strings.matchAdd),
                );
        }
        return InkWell(
          onTap: onTap,
          borderRadius: BorderRadius.circular(8),
          child: Padding(
            padding: const EdgeInsets.symmetric(vertical: 4),
            child: Row(
              children: [
                ServiceGlyphIcon(
                  ServiceIdentity.forProvider(profile.provider).glyph,
                  size: 16,
                  color: colors.onSurfaceVariant,
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(profile.displayName, style: text.labelLarge, maxLines: 1, overflow: TextOverflow.ellipsis),
                      Text(
                        line,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: text.bodySmall?.copyWith(color: colors.onSurfaceVariant),
                      ),
                    ],
                  ),
                ),
                ?trailing,
              ],
            ),
          ),
        );
      },
    );
  }
}

/// A kept playlist's lines: each account's 找到 n/m (or matching), and 查看歌单.
class _PlaylistLines extends ConsumerWidget {
  const _PlaylistLines({required this.entryId, required this.profiles});

  final String entryId;
  final List<Profile> profiles;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = InboxStrings.of(context);
    final repository = ref.read(inboxRepositoryProvider);
    final matcher = ref.read(inboxPlaylistMatcherProvider);
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    return ValueListenableBuilder<InboxPlaylistMatchProgress?>(
      valueListenable: matcher.active,
      builder: (context, active, _) => Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          for (final p in profiles)
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 4),
              child: Row(
                children: [
                  ServiceGlyphIcon(
                    ServiceIdentity.forProvider(p.provider).glyph,
                    size: 16,
                    color: colors.onSurfaceVariant,
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Text(
                      '${p.displayName} · ${_status(strings, repository.playlistMatch(entryId, p.id), active, p.id)}',
                      style: text.bodySmall?.copyWith(color: colors.onSurfaceVariant),
                    ),
                  ),
                ],
              ),
            ),
          TextButton.icon(
            icon: const Icon(YoinSymbols.playlist, size: 18),
            label: Text(strings.playlistView),
            onPressed: () => openInboxPlaylist(context, entryId),
          ),
        ],
      ),
    );
  }

  String _status(InboxStrings s, InboxPlaylistMatch? match, InboxPlaylistMatchProgress? active, String profileId) {
    if (active != null && active.entryId == entryId && active.profileId == profileId) {
      return s.playlistMatchingCount(active.done, active.total);
    }
    if (match == null) return s.playlistQueued;
    return s.playlistFoundCount(match.foundCount, match.effectiveTotal);
  }
}
