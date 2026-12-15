/// What a note's mention points at for the account in use (Android
/// data/notes/MentionResolver.kt, owner 2026-11-22), locally (no service is
/// asked):
///  1. by id: a mention whose id names the item on this account
///     ([MentionAccounts.idFits]: same provider, and the mention names this
///     account, or doesn't say, or its id is global) is that item;
///  2. by name: any other mention (a Spotify mention read on Subsonic, or
///     another Subsonic server's) is matched by title + artist (+ album for a
///     track) against the tracks and albums this account knows
///     ([MentionMatcher]): its plays, notes and track → album answers. An
///     artist has no local record to match;
///  3. elsewhere (YOI-94): another account on this device owns the item
///     ([MentionAccounts.owner]): tappable, it opens in that account;
///  4. otherwise unresolved: drawn as plain text in the text's own colour, not
///     tappable.
library;

import 'package:flutter/foundation.dart';

import '../memory/memory_store.dart';
import '../memory/track_album_links.dart';
import '../model/model.dart';
import 'mention_matcher.dart';
import 'note_markup.dart';

/// An account on this device as mentions see it (Android MentionAccountRef):
/// its profile, the provider its ids belong to, and its account key as every
/// device knows it (Android AccountKeys; null when not known).
@immutable
final class MentionAccount {
  const MentionAccount(this.profileId, this.provider, {this.key});

  final String profileId;
  final String provider;
  final String? key;

  @override
  bool operator ==(Object other) =>
      other is MentionAccount && other.profileId == profileId && other.provider == provider && other.key == key;

  @override
  int get hashCode => Object.hash(profileId, provider, key);

  @override
  String toString() => 'MentionAccount($profileId, $provider, $key)';
}

/// Which account a mention's id belongs to (YOI-94, `:shared`
/// notes/MentionAccounts.kt): the @ picker searches any account on the
/// device, so a note can name another account's song. Spotify ids and Apple
/// Music catalogue ids mean the same item on every account of their service;
/// a Subsonic id (or an Apple Music library id) means something only on its
/// own server or listener, which the mention's `acc` names
/// ([NoteMention.account]).
abstract final class MentionAccounts {
  static const _spotify = 'spotify';
  static const _appleMusic = 'applemusic';

  /// Whether [provider]'s id [id] names the same item on every account of that service.
  static bool idIsGlobal(String provider, String id) => switch (provider) {
    _spotify => true,
    _appleMusic => !_isAppleLibraryId(id),
    _ => false,
  };

  /// Whether [mention]'s own id names the item on [account] (the one in use):
  /// same provider, and the id is global, or the mention names this account,
  /// or either side doesn't say (a mention written before `acc` is trusted as
  /// it always was).
  static bool idFits(NoteMention mention, MentionAccount account) {
    if (mention.provider != account.provider) return false;
    final named = mention.account;
    if (named == null) return true;
    return account.key == null || named == account.key || idIsGlobal(mention.provider, mention.id);
  }

  /// The account among [others] (this device's other accounts) that owns
  /// [mention]'s item: the one its `acc` names, else, for a global id, the
  /// first account of its service; null when none does (a Subsonic mention
  /// with no `acc` could be any server's).
  static MentionAccount? owner(NoteMention mention, List<MentionAccount> others) {
    final named = mention.account;
    if (named != null) {
      for (final other in others) {
        if (other.key == named && other.provider == mention.provider) return other;
      }
    }
    if (!idIsGlobal(mention.provider, mention.id)) return null;
    for (final other in others) {
      if (other.provider == mention.provider) return other;
    }
    return null;
  }

  /// Apple Music library ids ("library:…", or a bare "i." / "l." resource id) are per listener.
  static bool _isAppleLibraryId(String id) => id.startsWith('library:') || id.startsWith('i.') || id.startsWith('l.');
}

enum MentionVia {
  /// The mention's own id (same provider as the account).
  id,

  /// Matched by name against what the account knows locally.
  name,
}

/// A key for what a mention resolves to: its item and the account it names
/// (two mentions of one Subsonic id on different servers answer differently).
typedef MentionKey = ({MentionRef ref, String? account});

extension NoteMentionKey on NoteMention {
  MentionKey get key => (ref: ref, account: account);
}

sealed class MentionResolution {
  const MentionResolution(this.mention);

  final NoteMention mention;
}

/// [id] is an item of the account in use.
final class MentionResolved extends MentionResolution {
  const MentionResolved(super.mention, this.id, this.via);

  final MediaId id;
  final MentionVia via;
}

/// Another account on this device ([owner]) has it as [id]: tappable, it
/// opens there (after the one-off switching notice and the switch).
final class MentionElsewhere extends MentionResolution {
  const MentionElsewhere(super.mention, this.owner, this.id);

  final MentionAccount owner;
  final MediaId id;
}

/// Nothing here answers to it.
final class MentionUnresolved extends MentionResolution {
  const MentionUnresolved(super.mention);
}

/// One local name a mention can be matched against.
@immutable
final class MentionNameRow {
  const MentionNameRow(this.id, this.title, {this.artist, this.album});

  final MediaId id;
  final String title;
  final String? artist;
  final String? album;
}

/// The names an account knows locally.
abstract interface class MentionNameLookup {
  Future<List<MentionNameRow>> tracks();

  Future<List<MentionNameRow>> albums();
}

/// Names from the account's Memory rows: songs played in Yoin, songs with
/// notes, songs whose album was looked up, and albums played in Yoin.
final class MemoryMentionNameLookup implements MentionNameLookup {
  const MemoryMentionNameLookup(this.store, {this.links});

  final MemoryStore store;
  final TrackAlbumLinkStore? links;

  @override
  Future<List<MentionNameRow>> tracks() async => [
    for (final t in await store.trackPlays())
      if (t.title.trim().isNotEmpty) MentionNameRow(t.trackId, t.title, artist: t.artist, album: t.album),
    for (final n in await store.songNotes())
      if (n.title.trim().isNotEmpty) MentionNameRow(n.trackId, n.title, artist: n.artist),
    for (final l in (await links?.links())?.values ?? const <TrackAlbumLink>[])
      if (l.title.trim().isNotEmpty) MentionNameRow(l.trackId, l.title, artist: l.artist, album: l.albumName),
  ];

  @override
  Future<List<MentionNameRow>> albums() async => [
    for (final a in await store.albumPlays())
      if (a.albumName.trim().isNotEmpty) MentionNameRow(a.albumId, a.albumName, artist: a.artistName),
  ];
}

final class LocalMentionResolver {
  const LocalMentionResolver({required this.account, required this.names, this.others = const []});

  final MentionAccount? account;
  final MentionNameLookup? names;

  /// This device's other accounts, which a mention may name instead (YOI-94).
  final List<MentionAccount> others;

  Future<MentionResolution> resolve(NoteMention mention) async {
    final current = account;
    if (current == null) return MentionUnresolved(mention);
    if (MentionAccounts.idFits(mention, current)) {
      return MentionResolved(mention, MediaId(current.provider, mention.id), MentionVia.id);
    }
    MediaId? found;
    try {
      found = await _byName(mention, current.provider);
    } catch (_) {
      found = null;
    }
    if (found != null) return MentionResolved(mention, found, MentionVia.name);
    final owner = MentionAccounts.owner(mention, [
      for (final other in others)
        if (other.profileId != current.profileId) other,
    ]);
    if (owner != null) return MentionElsewhere(mention, owner, MediaId(owner.provider, mention.id));
    return MentionUnresolved(mention);
  }

  Future<MediaId?> _byName(NoteMention mention, String provider) async {
    final lookup = names;
    if (lookup == null) return null;
    bool mine(MentionNameRow row) => row.id.provider == provider;
    switch (mention.kind) {
      case MentionKind.track:
        final rows = (await lookup.tracks())
            .where((row) => mine(row) && MentionMatcher.namesMatchTrack(mention, row.title, row.artist, row.album))
            .toList();
        if (rows.isEmpty) return null;
        // A row that names the same album beats one that doesn't say.
        final named = _isBlank(mention.album) ? null : rows.where((row) => !_isBlank(row.album)).firstOrNull;
        return (named ?? rows.first).id;
      case MentionKind.album:
        return (await lookup.albums())
            .where((row) => mine(row) && MentionMatcher.namesMatchAlbum(mention, row.title, row.artist))
            .firstOrNull
            ?.id;
      case MentionKind.artist:
        return null;
    }
  }

  static bool _isBlank(String? s) => s == null || isBlank(s);
}
