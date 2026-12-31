/// The Inbox's "+" sheet (Android ui/inbox/InboxAddSheet.kt; iOS
/// Library/Inbox/InboxAddSheet.swift): one field that takes a music link or a
/// Navidrome share (kept as sharing it does, the receipt in the sheet), a
/// pasted song list (拆成歌单, the confirm page), or words to search the
/// account in use for (each hit 加入 / 已在收件箱); then 扫描专辑条码 (Scan
/// Kit's scanning page, MusicBrainz for the album; typed digits where there is
/// no scanner). HarmonyOS reads no clipboard on its own: the field takes a
/// paste from the system's own paste menu. No 听歌识曲 (no ShazamKit here).
library;

import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../app/providers.dart';
import '../data/inbox/inbox_models.dart';
import '../data/inbox/inbox_providers.dart';
import '../data/inbox/musicbrainz_barcode.dart';
import '../data/inbox/navidrome_share.dart';
import '../data/inbox/share_to_inbox.dart';
import '../data/inbox/text_song_list.dart';
import '../data/model/model.dart';
import '../data/openin/music_link.dart';
import '../data/openin/open_in_settings.dart';
import '../data/source/music_source.dart';
import '../openin/open_in_strings.dart';
import '../platform/inbox/inbox_host.dart';
import '../playback/playback_controller.dart';
import '../shell/bar_suppression.dart';
import '../ui/component/media_artwork.dart';
import 'inbox_strings.dart';
import 'inbox_text_list_page.dart';
import 'share_receipt.dart';

/// The "+" sheet; [text] (the drop area's 粘贴, YOI-97) starts in its field, read as typed.
Future<void> showInboxAddSheet(BuildContext context, {String text = ''}) => showModalBottomSheet<void>(
  context: context,
  isScrollControlled: true,
  showDragHandle: true,
  useSafeArea: true,
  backgroundColor: Theme.of(context).colorScheme.surfaceContainer,
  builder: (_) => ChromeBarSuppression(child: InboxAddSheet(text: text)),
);

/// What the field's text reads as.
sealed class InboxFieldText {
  const InboxFieldText();

  static InboxFieldText of(String text) {
    final t = text.trim();
    if (t.isEmpty) return const InboxFieldEmpty();
    final link = MusicLinkParser.findFirst(t);
    if (link != null) return InboxFieldLink(service: link.service.wire);
    if (NavidromeShareParser.findFirst(t) != null || NavidromeShareParser.findLoginLink(t) != null) {
      return const InboxFieldLink(service: navidromeService);
    }
    if (t.contains('\n') || t.contains('、') || t.contains('；')) {
      final list = TextSongListParser.parse(t);
      if (list.isList) return InboxFieldList(list);
    }
    return InboxFieldSearch(t);
  }
}

final class InboxFieldEmpty extends InboxFieldText {
  const InboxFieldEmpty();
}

final class InboxFieldLink extends InboxFieldText {
  const InboxFieldLink({required this.service});
  final String service;
}

final class InboxFieldList extends InboxFieldText {
  const InboxFieldList(this.list);
  final TextSongList list;
}

final class InboxFieldSearch extends InboxFieldText {
  const InboxFieldSearch(this.query);
  final String query;
}

/// The barcode way's state.
sealed class _Barcode {
  const _Barcode();
}

final class _BarcodeDigits extends _Barcode {
  const _BarcodeDigits();
}

final class _BarcodeLooking extends _Barcode {
  const _BarcodeLooking();
}

final class _BarcodeFound extends _Barcode {
  const _BarcodeFound(this.code, this.release);
  final String code;
  final BarcodeRelease release;
}

final class _BarcodeNone extends _Barcode {
  const _BarcodeNone();
}

/// MusicBrainz not reached (offline, timed out, a server error): no "no album", with the code kept for Retry.
final class _BarcodeFailed extends _Barcode {
  const _BarcodeFailed(this.code);
  final String code;
}

class InboxAddSheet extends ConsumerStatefulWidget {
  const InboxAddSheet({super.key, this.text = ''});

  /// What the field starts with (pasted text), read at once.
  final String text;

  @override
  ConsumerState<InboxAddSheet> createState() => _InboxAddSheetState();
}

class _InboxAddSheetState extends ConsumerState<InboxAddSheet> {
  final _field = TextEditingController();
  final _digits = TextEditingController();
  InboxFieldText _read = const InboxFieldEmpty();
  ValueListenable<ShareToInboxState>? _receipt;
  _Barcode? _barcode;
  Timer? _debounce;
  int _searchSerial = 0;
  SearchResults? _results;
  bool _searchFailed = false;
  final _added = <String>{};

  @override
  void initState() {
    super.initState();
    if (widget.text.trim().isNotEmpty) {
      _field.text = widget.text.trim();
      _read = InboxFieldText.of(_field.text);
      final read = _read;
      if (read is InboxFieldSearch) {
        _debounce = Timer(Duration.zero, () => unawaited(_search(read.query)));
      }
    }
  }

  @override
  void dispose() {
    _debounce?.cancel();
    _field.dispose();
    _digits.dispose();
    super.dispose();
  }

  void _onText(String text) {
    final read = InboxFieldText.of(text);
    setState(() {
      _read = read;
      _searchFailed = false;
      if (read is! InboxFieldSearch) _results = null;
    });
    _debounce?.cancel();
    if (read is InboxFieldSearch) {
      _debounce = Timer(const Duration(milliseconds: 350), () => unawaited(_search(read.query)));
    }
  }

  Future<void> _search(String query) async {
    final serial = ++_searchSerial;
    try {
      final source = await ref.read(activeSourceProvider.future);
      if (source == null) return;
      final results = await source.library.search(query, trackCount: 8, albumCount: 5, artistCount: 0);
      if (mounted && serial == _searchSerial) setState(() => _results = results);
    } catch (_) {
      if (mounted && serial == _searchSerial) setState(() => _searchFailed = true);
    }
  }

  void _keepLink() {
    setState(() => _receipt = ref.read(shareToInboxProvider).share(_field.text));
  }

  Future<void> _addHit(MusicSource source, {Track? track, Album? album}) async {
    final strings = InboxStrings.of(context);
    final profileId = await ref.read(inboxAccountsProvider).activeProfileId();
    final cover = (track?.coverArt ?? album?.coverArt);
    final draft = track != null
        ? InboxDraft(
            kind: InboxKind.song,
            title: track.title ?? '',
            artist: track.artist ?? '',
            album: track.album,
            artworkUrl: cover == null ? null : source.resolveCoverUrl(cover, size: 600),
            coverKey: cover?.storageKey,
            coverProfileId: profileId,
            isrc: source.trackCodes?.isrcOf(track.id),
            durationSec: track.durationSec,
            origin: InboxOrigin.searched,
            originProvider: track.id.provider,
            originId: track.id.rawId,
            known: profileId == null
                ? null
                : InboxKnownMatch(
                    profileId,
                    InboxMatch.found(
                      provider: track.id.provider,
                      mediaId: track.id.rawId,
                      title: track.title ?? '',
                      detail: track.album,
                      year: track.year,
                      inLibrary: track.isStarred,
                    ),
                  ),
          )
        : InboxDraft(
            kind: InboxKind.album,
            title: album!.name,
            artist: album.artist ?? '',
            artworkUrl: cover == null ? null : source.resolveCoverUrl(cover, size: 600),
            coverKey: cover?.storageKey,
            coverProfileId: profileId,
            origin: InboxOrigin.searched,
            originProvider: album.id.provider,
            originId: album.id.rawId,
            known: profileId == null
                ? null
                : InboxKnownMatch(
                    profileId,
                    InboxMatch.found(
                      provider: album.id.provider,
                      mediaId: album.id.rawId,
                      title: album.name,
                      detail: album.artist,
                      year: album.year,
                      trackCount: album.songCount,
                      inLibrary: album.isStarred,
                    ),
                  ),
          );
    final result = await ref.read(inboxCoordinatorProvider).add(draft);
    if (!mounted) return;
    setState(() => _added.add('${draft.kind.token}:${track?.id ?? album?.id}'));
    _say(result.wasListed ? strings.quickAddMoved : strings.quickAddAdded);
  }

  void _say(String text) {
    try {
      ref.read(playbackControllerProvider.notifier).showMessage(text);
    } catch (_) {}
  }

  Future<void> _scan() async {
    final host = ref.read(inboxHostProvider);
    if (!host.canScan) {
      setState(() => _barcode = const _BarcodeDigits());
      return;
    }
    final scanned = await host.scanBarcode();
    if (!mounted) return;
    switch (scanned) {
      case BarcodeScanned(:final code):
        await _lookUp(code);
      case BarcodeScanCancelled():
        break;
      case BarcodeScanUnavailable():
        setState(() => _barcode = const _BarcodeDigits());
    }
  }

  Future<void> _lookUp(String code) async {
    setState(() => _barcode = const _BarcodeLooking());
    _Barcode answer;
    try {
      final release = await ref.read(musicBrainzBarcodeProvider).release(code);
      answer = release == null ? const _BarcodeNone() : _BarcodeFound(code, release);
    } catch (e) {
      debugPrint('inbox: barcode not looked up: ${e.runtimeType}');
      answer = _BarcodeFailed(code);
    }
    if (!mounted) return;
    setState(() => _barcode = answer);
  }

  Future<void> _addRelease(_BarcodeFound found) async {
    final strings = InboxStrings.of(context);
    final result = await ref
        .read(inboxCoordinatorProvider)
        .add(
          InboxDraft(
            kind: InboxKind.album,
            title: found.release.title,
            artist: found.release.artist,
            artworkUrl: found.release.coverUrl,
            upc: MusicBrainzBarcodeClient.normalize(found.code),
            origin: InboxOrigin.scanned,
          ),
        );
    if (!mounted) return;
    _say(result.wasListed ? strings.quickAddMoved : strings.quickAddAdded);
    Navigator.of(context).maybePop();
  }

  @override
  Widget build(BuildContext context) {
    final receipt = _receipt;
    if (receipt != null) {
      return SafeArea(
        child: ShareReceipt(state: receipt, text: _field.text, onDone: () => Navigator.of(context).maybePop()),
      );
    }
    final strings = InboxStrings.of(context);
    final text = Theme.of(context).textTheme;
    final colors = Theme.of(context).colorScheme;
    return Padding(
      padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(context).bottom),
      child: ConstrainedBox(
        constraints: BoxConstraints(maxHeight: MediaQuery.sizeOf(context).height * 0.85),
        child: ListView(
          shrinkWrap: true,
          padding: const EdgeInsets.fromLTRB(16, 0, 16, 24),
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(8, 4, 8, 16),
              child: Text(strings.sheetTitle, style: text.titleLarge),
            ),
            TextField(
              controller: _field,
              autofocus: true,
              minLines: 1,
              maxLines: 5,
              keyboardType: TextInputType.multiline,
              decoration: InputDecoration(
                hintText: strings.sheetSearchHint,
                prefixIcon: const Icon(YoinSymbols.search),
                filled: true,
                border: OutlineInputBorder(borderRadius: BorderRadius.circular(28), borderSide: BorderSide.none),
                suffixIcon: _field.text.isEmpty
                    ? null
                    : IconButton(
                        tooltip: strings.close,
                        icon: const Icon(YoinSymbols.close),
                        onPressed: () {
                          _field.clear();
                          _onText('');
                        },
                      ),
              ),
              onChanged: _onText,
            ),
            const SizedBox(height: 4),
            _sourcesLine(context, strings),
            const SizedBox(height: 8),
            ..._readOut(context, strings),
            const SizedBox(height: 8),
            _barcodeWay(context, strings, colors),
          ],
        ),
      ),
    );
  }

  Widget _sourcesLine(BuildContext context, InboxStrings strings) {
    final settings = ref.watch(openInSettingsProvider);
    final openIn = OpenInStrings.of(context);
    final on = [
      for (final s in MusicLinkService.values)
        if (settings.isServiceEnabled(s)) openIn.service(s),
    ];
    final shown = on.take(4).join(strings.sheetPasteSourcesSeparator);
    final line = on.length > 4
        ? strings.sheetPasteSourcesMore(shown, on.length - 4, on.length)
        : strings.sheetPasteSources(shown);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16),
      child: Text(
        line,
        style: Theme.of(context).textTheme.bodySmall?.copyWith(color: Theme.of(context).colorScheme.onSurfaceVariant),
      ),
    );
  }

  List<Widget> _readOut(BuildContext context, InboxStrings strings) {
    final read = _read;
    switch (read) {
      case InboxFieldEmpty():
        return const [];
      case InboxFieldLink():
        return [
          FilledButton.icon(
            icon: const Icon(YoinSymbols.watchLater),
            label: Text(strings.sheetAdd),
            onPressed: _keepLink,
          ),
        ];
      case InboxFieldList(:final list):
        return [
          FilledButton.tonalIcon(
            icon: const Icon(YoinSymbols.playlist),
            label: Text('${strings.textListTitle} · ${strings.matchTracks(list.songs.length)}'),
            onPressed: () async {
              final navigator = Navigator.of(context);
              final kept = await openInboxTextList(context, _field.text);
              if (kept && mounted) await navigator.maybePop();
            },
          ),
        ];
      case InboxFieldSearch():
        return _searchHits(context, strings);
    }
  }

  List<Widget> _searchHits(BuildContext context, InboxStrings strings) {
    final source = ref.watch(activeSourceProvider).value;
    final results = _results;
    final colors = Theme.of(context).colorScheme;
    if (source == null) return [ListTile(title: Text(strings.sheetNoAccount))];
    if (_searchFailed) return [ListTile(title: Text(strings.sheetSearchFailed))];
    if (results == null) {
      return const [
        Padding(
          padding: EdgeInsets.all(16),
          child: Center(child: CircularProgressIndicator()),
        ),
      ];
    }
    if (results.tracks.isEmpty && results.albums.isEmpty) return [ListTile(title: Text(strings.sheetNoResults))];
    final repository = ref.read(inboxRepositoryProvider);
    Widget hit({Track? track, Album? album}) {
      final kind = track != null ? InboxKind.song : InboxKind.album;
      final title = track?.title ?? album!.name;
      final artist = track?.artist ?? album?.artist ?? '';
      final listed =
          _added.contains('${kind.token}:${track?.id ?? album?.id}') || repository.isListed(kind, title, artist);
      final cover = track?.coverArt ?? album?.coverArt;
      return ListTile(
        contentPadding: const EdgeInsets.symmetric(horizontal: 8),
        leading: SizedBox.square(
          dimension: 48,
          child: MediaArtwork(
            url: cover == null ? null : source.resolveCoverUrl(cover, size: 144),
            fallbackIcon: track != null ? YoinSymbols.musicNote : YoinSymbols.album,
            circle: track != null,
            radius: 8,
          ),
        ),
        title: Text(title, maxLines: 1, overflow: TextOverflow.ellipsis),
        subtitle: Text(
          [if (album != null) strings.kindAlbum, artist].where((s) => s.isNotEmpty).join(' · '),
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
        ),
        trailing: listed
            ? Text(strings.sheetAdded, style: TextStyle(color: colors.onSurfaceVariant))
            : IconButton(
                tooltip: strings.sheetAdd,
                icon: const Icon(YoinSymbols.add),
                onPressed: () => unawaited(_addHit(source, track: track, album: album)),
              ),
      );
    }

    return [
      for (final t in results.tracks.take(8)) hit(track: t),
      for (final a in results.albums.take(5)) hit(album: a),
    ];
  }

  Widget _barcodeWay(BuildContext context, InboxStrings strings, ColorScheme colors) {
    final barcode = _barcode;
    final text = Theme.of(context).textTheme;
    final tile = Card(
      elevation: 0,
      color: colors.surfaceContainerHigh,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(20)),
      child: ListTile(
        leading: const Icon(YoinSymbols.qr),
        title: Text(strings.sheetScan),
        subtitle: Text(strings.sheetScanHint),
        onTap: () => unawaited(_scan()),
      ),
    );
    return switch (barcode) {
      null => tile,
      _BarcodeDigits() => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          tile,
          const SizedBox(height: 8),
          TextField(
            controller: _digits,
            keyboardType: TextInputType.number,
            decoration: InputDecoration(
              labelText: strings.sheetBarcodeDigits,
              suffixIcon: TextButton(
                onPressed: () {
                  final code = MusicBrainzBarcodeClient.normalize(_digits.text);
                  if (code != null) unawaited(_lookUp(code));
                },
                child: Text(strings.sheetBarcodeLookUp),
              ),
            ),
            onSubmitted: (value) {
              final code = MusicBrainzBarcodeClient.normalize(value);
              if (code != null) unawaited(_lookUp(code));
            },
          ),
        ],
      ),
      _BarcodeLooking() => const Padding(
        padding: EdgeInsets.all(16),
        child: Center(child: CircularProgressIndicator()),
      ),
      _BarcodeNone() => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          ListTile(leading: const Icon(YoinSymbols.info), title: Text(strings.sheetBarcodeNone)),
          TextButton(onPressed: () => unawaited(_scan()), child: Text(strings.sheetScanAgain)),
        ],
      ),
      _BarcodeFailed(:final code) => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          ListTile(leading: const Icon(YoinSymbols.info), title: Text(strings.sheetBarcodeOffline)),
          Wrap(
            alignment: WrapAlignment.end,
            spacing: 8,
            children: [
              TextButton(onPressed: () => unawaited(_scan()), child: Text(strings.sheetScanAgain)),
              FilledButton.tonal(onPressed: () => unawaited(_lookUp(code)), child: Text(strings.sheetBarcodeRetry)),
            ],
          ),
        ],
      ),
      final _BarcodeFound found => Card(
        elevation: 0,
        color: colors.surfaceContainerHigh,
        child: Padding(
          padding: const EdgeInsets.all(12),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(strings.sheetBarcodeFound, style: text.labelMedium?.copyWith(color: colors.onSurfaceVariant)),
              const SizedBox(height: 8),
              Row(
                children: [
                  SizedBox.square(
                    dimension: 64,
                    child: MediaArtwork(url: found.release.coverUrl, fallbackIcon: YoinSymbols.album, radius: 12),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          found.release.title,
                          style: text.titleMedium,
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                        ),
                        Text(
                          [found.release.artist, if (found.release.year != null) '${found.release.year}'].join(' · '),
                          style: text.bodyMedium?.copyWith(color: colors.onSurfaceVariant),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 8),
              Wrap(
                alignment: WrapAlignment.end,
                spacing: 8,
                children: [
                  TextButton(onPressed: () => unawaited(_scan()), child: Text(strings.sheetScanAgain)),
                  FilledButton(onPressed: () => unawaited(_addRelease(found)), child: Text(strings.sheetAdd)),
                ],
              ),
            ],
          ),
        ),
      ),
    };
  }
}
