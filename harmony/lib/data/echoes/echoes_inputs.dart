// HarmonyOS's rows as 回响 / Echoes' plain inputs (Android
// data/echoes/EchoesInputs.kt, iOS EchoesInputs): every timestamp becomes a
// date in the device's time zone here, so the shared rules only ever see
// calendar dates. Pure; unit-tested.
//
// HarmonyOS keeps no per-day play history (MemoryStore holds an album's play
// count and its first and last play, the activity log one row per entity), so
// it hands the rules no listens: a past year with nothing written has nothing
// to show here, where Android and iOS show what was played that day.
import '../memory/memory_ledger.dart';
import '../memory/memory_store.dart';
import '../model/model.dart';
import 'echoes_models.dart';
import 'yoin_echoes.dart';

/// [ms]'s calendar date on this device.
EchoDate echoDateOfMs(int ms) => EchoDate.of(DateTime.fromMillisecondsSinceEpoch(ms));

/// One account's album, song or score key (Android ledgerAlbumKey): `profileId|provider|rawId`.
String echoKey(String profileId, MediaId id) => '$profileId|${id.provider}|${id.rawId}';

/// A ledger entry as a writing; null for kinds 回响 doesn't show (a title is a name, not writing).
EchoWriting? echoWritingOf(MemoryLedgerEntry e) {
  final kind = switch (e.kind) {
    MemoryLedgerKind.review => EchoWritingKind.review,
    MemoryLedgerKind.songNote => EchoWritingKind.songNote,
    MemoryLedgerKind.albumRating => EchoWritingKind.albumRating,
    MemoryLedgerKind.trackRating => EchoWritingKind.trackRating,
    MemoryLedgerKind.title => null,
  };
  if (kind == null) return null;
  final album = e.album;
  return EchoWriting(
    id: e.id,
    kind: kind,
    date: echoDateOfMs(e.at),
    at: e.at,
    albumKey: album?.key,
    albumName: album?.name,
    artist: album?.artist,
    coverKey: album?.cover?.storageKey,
    songKey: e.songId == null ? null : echoKey(e.profileId, e.songId!),
    trackTitle: e.trackTitle,
    text: e.text,
    score: e.score,
    positionMs: e.positionMs,
  );
}

/// One of [profileId]'s album notes as a writing (the HarmonyOS ledger has no album-note rows; Android's has).
EchoWriting? echoWritingOfAlbumNote(AlbumNote note, String profileId) {
  if (note.isBlank) return null;
  final name = note.albumName.trim();
  final artist = note.artist.trim();
  return EchoWriting(
    id: 'album-note:${note.id}',
    kind: EchoWritingKind.albumNote,
    date: echoDateOfMs(note.createdAt),
    at: note.createdAt,
    albumKey: echoKey(profileId, note.albumId),
    albumName: name.isEmpty ? null : name,
    artist: artist.isEmpty ? null : artist,
    text: note.content,
  );
}

/// The writings among [entries] and [albumNotes] (each with its account) on [today]'s month-day in past years.
List<EchoWriting> echoWritingsOn(
  EchoDate today, {
  required List<MemoryLedgerEntry> entries,
  List<(String, AlbumNote)> albumNotes = const [],
}) => [
  for (final e in entries)
    if (YoinEchoes.onThisDay(echoDateOfMs(e.at), today)) ?echoWritingOf(e),
  for (final (profileId, note) in albumNotes)
    if (YoinEchoes.onThisDay(echoDateOfMs(note.createdAt), today)) ?echoWritingOfAlbumNote(note, profileId),
];

/// `profileId|provider|albumId` back into its parts; null when it isn't one (Android EchoAlbumRef).
final class EchoAlbumRef {
  const EchoAlbumRef(this.profileId, this.provider, this.rawId);

  final String profileId;
  final String provider;
  final String rawId;

  MediaId get mediaId => MediaId(provider, rawId);

  static EchoAlbumRef? parse(String? key) {
    if (key == null) return null;
    final first = key.indexOf('|');
    if (first <= 0) return null;
    final second = key.indexOf('|', first + 1);
    if (second <= first + 1 || second >= key.length - 1) return null;
    final provider = key.substring(first + 1, second);
    if (provider.contains(':')) return null;
    return EchoAlbumRef(key.substring(0, first), provider, key.substring(second + 1));
  }
}
