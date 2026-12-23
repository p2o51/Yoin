/// The mentions in drawn notes for the account in use (Android
/// ui/notes/NoteMentions.kt + NoteNavigation.kt): whether each resolves
/// ([NoteMentions.isResolved], read in build: an answer that lands later
/// redraws) and where a tap goes ([NoteMentions.open]). A mention on the
/// account's own provider resolves at once; another provider's is matched by
/// name in the background. Unresolved ones draw as plain text and take no tap
/// (owner 2026-11-22). The answers are the account's: a switch starts over.
/// A mention another account on this device owns (YOI-94: it names that
/// account, `acc`) is tappable too: the one-off switching notice, the switch,
/// then it opens there.
library;

import 'dart:async';

import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/memory/memory_store.dart';
import '../data/memory/track_album_links.dart';
import '../data/model/model.dart';
import '../data/notes/mention_resolver.dart';
import '../data/notes/note_backlinks.dart';
import '../data/notes/note_markup.dart';
import '../data/profile/profile.dart';
import '../data/source/music_source.dart';
import '../data/sync/cloud_sync_providers.dart';
import '../data/sync/identity/account_keys.dart';
import '../detail/detail_routes.dart';
import '../detail/scrapbook_focus.dart';
import '../memories/memories_ui_state.dart';
import '../memories/other_profiles.dart';
import '../settings/account_identity.dart';
import '../settings/settings_view_model.dart';
import '../shell/shell_state.dart' show navigatorContextFrom;
import '../theme/tokens.dart';

/// A profile's account key as every device knows it (Android
/// AccountKeys.of): its sync binding's id, else a Subsonic server + user
/// fingerprint; null when neither is known. Tests replace it.
final mentionAccountKeyProvider = Provider<Future<String?> Function(Profile profile)>((ref) {
  final repo = ref.watch(profileRepositoryProvider);
  return (profile) async {
    try {
      final sync = ref.read(cloudSyncProvider);
      return await AccountKeys(binding: sync.bindingFor, credentials: repo.credentials).of(profile);
    } catch (_) {
      // No sync store here: a Subsonic account's key is still its fingerprint's.
      try {
        return await AccountKeys(binding: (_) async => null, credentials: repo.credentials).of(profile);
      } catch (_) {
        return null;
      }
    }
  };
});

/// This device's accounts as mentions see them (YOI-94): the one in use and
/// the others Yoin can switch to, each with its account key, and their faces
/// (name, service, avatar shape) for the switching notice and the @ picker.
@immutable
final class MentionAccountsOnDevice {
  const MentionAccountsOnDevice({this.current, this.others = const [], this.faces = const {}, this.all = const []});

  static const none = MentionAccountsOnDevice();

  final MentionAccount? current;
  final List<MentionAccount> others;

  /// Every account here by profile id (the one in use too), as the notice and the picker name them.
  final Map<String, MemoryOtherProfile> faces;

  /// The one in use and the others, in the device's order.
  final List<MentionAccount> all;

  /// The others' faces only: an account to switch to.
  MemoryOtherProfile? owner(String profileId) => profileId == current?.profileId ? null : faces[profileId];
}

/// Rebuilt with the account in use and when an account is edited.
final mentionAccountsProvider = FutureProvider<MentionAccountsOnDevice>((ref) async {
  await ref.watch(activeSourceProvider.future);
  ref.watch(accountsRevisionProvider);
  final repo = ref.watch(profileRepositoryProvider);
  final keyOf = ref.watch(mentionAccountKeyProvider);
  final List<Profile> profiles;
  final Profile? active;
  try {
    profiles = await repo.profiles();
    active = await repo.activeProfile();
  } catch (_) {
    return MentionAccountsOnDevice.none;
  }
  final shapes = assignAvatarShapes([for (final p in profiles) p.id]);
  MentionAccount? current;
  final others = <MentionAccount>[];
  final all = <MentionAccount>[];
  final faces = <String, MemoryOtherProfile>{};
  for (final p in profiles) {
    final isActive = p.id == active?.id;
    ProfileCredentials? credentials;
    try {
      credentials = await repo.credentials(p.id);
    } catch (_) {
      credentials = null;
    }
    final card = accountCardFor(p, credentials, isActive: isActive, avatarShape: shapes[p.id] ?? 0);
    if (!isActive && usableOtherAccounts([card]).isEmpty) continue;
    final account = MentionAccount(p.id, p.provider, key: await keyOf(p));
    all.add(account);
    faces[p.id] = MemoryOtherProfile(id: p.id, name: card.title, provider: p.provider, shape: card.avatarShape);
    if (isActive) {
      current = account;
    } else {
      others.add(account);
    }
  }
  return MentionAccountsOnDevice(current: current, others: others, faces: faces, all: all);
});

/// Where a mention takes the reader.
sealed class NoteDestination {
  const NoteDestination();
}

/// An album's scrapbook (page 2); [focusTrack] brings one of its songs into view there.
final class NoteAlbumScrapbook extends NoteDestination {
  const NoteAlbumScrapbook(this.albumId, {this.focusTrack});

  final MediaId albumId;
  final MediaId? focusTrack;
}

final class NoteArtist extends NoteDestination {
  const NoteArtist(this.artistId, {this.name});

  final MediaId artistId;
  final String? name;
}

/// A surface that has to get out of the way before a detail page opens (Now
/// Playing closes itself, then opens on the app navigator): it hands [leave]
/// the page to open. Without one, the page opens from the tapped text.
class NoteMentionLeave extends InheritedWidget {
  const NoteMentionLeave({super.key, required this.leave, required super.child});

  final void Function(void Function(BuildContext navigator) open) leave;

  static void Function(void Function(BuildContext navigator) open)? maybeOf(BuildContext context) =>
      context.getInheritedWidgetOfExactType<NoteMentionLeave>()?.leave;

  @override
  bool updateShouldNotify(NoteMentionLeave oldWidget) => false;
}

/// Answers by mention (its item and the account it names) for the account in
/// use: true = resolved here or in another account (tappable, in the mention colour).
class NoteMentions extends Notifier<Map<MentionKey, bool>> {
  /// How long after opening a page another tap is taken as the same one.
  static const openCooldown = Duration(seconds: 1);

  final Set<MentionKey> _asked = {};
  final Map<MentionKey, String?> _artworks = {};
  final Set<MentionKey> _artworkAsked = {};
  int _generation = 0;
  bool _opening = false;
  DateTime? _openedAt;

  @override
  Map<MentionKey, bool> build() {
    // A new account (or its source landing) starts over.
    ref.watch(activeSourceProvider);
    _asked.clear();
    _artworks.clear();
    _artworkAsked.clear();
    _generation++;
    return const {};
  }

  /// The cover (or artist picture) a drawn mention shows before its name.
  /// Read in build like [isResolved]: null until it is known (asked for once
  /// in the background, a landing answer redraws), and for one with none.
  String? artworkUrl(NoteMention mention) {
    if (_artworks.containsKey(mention.key)) return _artworks[mention.key];
    if (_artworkAsked.add(mention.key)) {
      final generation = _generation;
      unawaited(
        Future.microtask(() async {
          String? url;
          try {
            url = await _artworkOf(mention);
          } on Object {
            url = null;
          }
          if (!ref.mounted || generation != _generation) return;
          _artworks[mention.key] = url;
          // A new map: the drawn notes redraw with the cover.
          if (url != null) state = {...state};
        }),
      );
    }
    return null;
  }

  /// A resolved mention's artwork: a song's cover from Yoin's plays, else the
  /// service; an album's from its plays, else the service; an artist's picture.
  /// One another account owns draws that account's cover (YOI-100).
  Future<String?> _artworkOf(NoteMention mention) async {
    final answer = await (await _resolver()).resolve(mention);
    if (answer is MentionElsewhere) return _elsewhereArtworkOf(answer);
    if (answer is! MentionResolved) return null;
    final source = await ref.read(activeSourceProvider.future);
    if (source == null) return null;
    final store = await ref.read(memoryStoreProvider.future);
    final id = answer.id;
    CoverRef? cover;
    switch (mention.kind) {
      case MentionKind.track:
        for (final t in await store?.trackPlays() ?? const <TrackPlays>[]) {
          if (t.trackId == id) cover = CoverRef.fromStorageKey(t.coverArtKey);
        }
        cover ??= (await source.trackLookup?.getTrack(id))?.coverArt;
      case MentionKind.album:
        cover = CoverRef.fromStorageKey((await store?.playsOf(id))?.coverArtKey);
        cover ??= (await source.library.getAlbum(id))?.coverArt;
      case MentionKind.artist:
        cover = (await source.library.getArtist(id))?.coverArt;
    }
    if (cover == null) return null;
    return source.resolveCoverUrl(cover, size: NoteEditorTokens.coverSize);
  }

  /// Another account's item (YOI-100, Android MentionArtwork): the account in
  /// use can't draw it, so its cover comes from the owner's own plays, else
  /// the owner's own source; a Subsonic cover id becomes a URL on the owner's
  /// server. Before, such a mention drew no cover at all.
  Future<String?> _elsewhereArtworkOf(MentionElsewhere answer) async {
    final others = await ref.read(otherProfileSourcesProvider.future);
    OtherProfileSource? owner;
    for (final other in others) {
      if (other.id == answer.owner.profileId) owner = other;
    }
    if (owner == null) return null;
    final id = answer.id;
    CoverRef? cover;
    switch (answer.mention.kind) {
      case MentionKind.track:
        for (final t in await owner.store.trackPlays()) {
          if (t.trackId == id) cover = CoverRef.fromStorageKey(t.coverArtKey);
        }
        cover ??= (await owner.trackLookup?.getTrack(id))?.coverArt;
      case MentionKind.album:
        cover = CoverRef.fromStorageKey((await owner.store.playsOf(id))?.coverArtKey);
        cover ??= (await owner.album(id))?.coverArt;
      case MentionKind.artist:
        return null;
    }
    final url = owner.coverFor(cover, size: NoteEditorTokens.coverSize);
    return url is CoverUrl ? url.url : null;
  }

  /// Read in build: never changes state synchronously; a missing answer is asked for in the background.
  bool isResolved(NoteMention mention) {
    final provider = ref.read(activeSourceProvider).value?.provider;
    if (provider == null) return false;
    // The id names the item here: a mention that names no account (every one
    // written before YOI-94), or names this one.
    final current = ref.read(mentionAccountsProvider).value?.current;
    if (current != null && current.provider == provider) {
      if (MentionAccounts.idFits(mention, current)) return true;
    } else if (mention.provider == provider && mention.account == null) {
      return true;
    }
    final known = state[mention.key];
    if (known != null) return known;
    if (_asked.add(mention.key)) {
      final generation = _generation;
      unawaited(
        Future(() async {
          final answer = await (await _resolver()).resolve(mention);
          if (!ref.mounted || generation != _generation) return;
          state = {...state, mention.key: answer is MentionResolved || answer is MentionElsewhere};
        }),
      );
    }
    return false;
  }

  /// Opens what [mention] names: an album's scrapbook, a song's album
  /// scrapbook on that song, an artist. One open at a time: a second tap while
  /// one is being looked up, or right after one opened, does nothing. One
  /// another account owns opens there, after the switch ([_openElsewhere]).
  Future<void> open(BuildContext context, NoteMention mention) => _launch(context, () async {
    final answer = await (await _resolver()).resolve(mention);
    return switch (answer) {
      MentionResolved() => destinationOf(answer),
      MentionElsewhere() => context.mounted ? _openElsewhere(context, answer) : null,
      MentionUnresolved() => null,
    };
  });

  /// The "switching accounts" notice, every time (YOI-100; Home's shelf asks
  /// once), the switch, then the mention opens in that account.
  /// Nothing opens here meanwhile (null).
  Future<NoteDestination?> _openElsewhere(BuildContext context, MentionElsewhere elsewhere) async {
    final owner = (await ref.read(mentionAccountsProvider.future)).owner(elsewhere.owner.profileId);
    if (!context.mounted) return null;
    if (owner == null) return null;
    // The desktop panel has no Navigator, and closes as the switch stops the music.
    context = navigatorContextFrom(context) ?? context;
    final container = ProviderScope.containerOf(context, listen: false);
    unawaited(
      requestAccountSwitch(
        context,
        owner: owner,
        subject: elsewhere.mention.title,
        purpose: AccountSwitchPurpose.openAlbum,
        // A word in a note doesn't look like a switch: asked every time (YOI-100).
        everyTime: true,
        proceed: () => unawaited(
          switchAccountThen(
            container,
            owner.id,
            provider: elsewhere.owner.provider,
            onLanded: (_) async {
              if (!context.mounted || !ref.mounted) return;
              await _launch(
                context,
                () => destinationOf(MentionResolved(elsewhere.mention, elsewhere.id, MentionVia.id)),
              );
            },
          ),
        ),
      ),
    );
    return null;
  }

  /// Opens where a 被提及 clipping was written: that album's scrapbook (a song
  /// note: on its song). One written in another account ([profileId], YOI-100)
  /// opens there, after the switch notice and the switch.
  Future<void> openSource(BuildContext context, BacklinkSource source, {String? profileId}) async {
    final current = (await ref.read(mentionAccountsProvider.future)).current?.profileId;
    if (!context.mounted) return;
    if (profileId != null && profileId != current) return _openSourceElsewhere(context, source, profileId);
    return _launch(context, () => _sourceDestination(source));
  }

  Future<NoteDestination?> _sourceDestination(BacklinkSource source) async {
    switch (source) {
      case BacklinkSongNote(:final albumId, :final trackId):
        final album = albumId ?? await _albumOf(trackId);
        return album == null ? null : NoteAlbumScrapbook(album, focusTrack: trackId);
      case BacklinkAlbumNote(:final albumId):
        return NoteAlbumScrapbook(albumId);
      case BacklinkReview(:final albumId):
        return NoteAlbumScrapbook(albumId);
    }
  }

  /// A clipping from another account: the notice (every time), the switch, then
  /// it opens as one of that account's own (Android openBacklinkElsewhere).
  Future<void> _openSourceElsewhere(BuildContext context, BacklinkSource source, String profileId) async {
    final owner = (await ref.read(mentionAccountsProvider.future)).owner(profileId);
    if (owner == null || !context.mounted) return;
    // The desktop panel has no Navigator, and closes as the switch stops the music.
    context = navigatorContextFrom(context) ?? context;
    final subject = switch (source) {
      BacklinkSongNote(:final trackTitle) => trackTitle,
      BacklinkAlbumNote(:final albumName) => albumName,
      BacklinkReview(:final albumName) => albumName ?? '',
    };
    final container = ProviderScope.containerOf(context, listen: false);
    await requestAccountSwitch(
      context,
      owner: owner,
      subject: subject,
      purpose: AccountSwitchPurpose.openAlbum,
      everyTime: true,
      proceed: () => unawaited(
        switchAccountThen(
          container,
          owner.id,
          provider: owner.provider,
          onLanded: (_) async {
            if (!context.mounted || !ref.mounted) return;
            await _launch(context, () => _sourceDestination(source));
          },
        ),
      ),
    );
  }

  /// Opens [albumId]'s scrapbook (a linked copy, from the scrapbook's "also showing" line).
  Future<void> openAlbumScrapbook(BuildContext context, MediaId albumId) =>
      _launch(context, () async => NoteAlbumScrapbook(albumId));

  /// A clipping's cover, from the storage key Yoin's plays kept. One from
  /// another account ([profileId], YOI-100) resolves on that account (a
  /// Subsonic cover id on its own server).
  String? coverUrl(String? coverKey, {String? profileId}) {
    final cover = CoverRef.fromStorageKey(coverKey);
    if (cover == null) return null;
    if (profileId != null) {
      for (final other in ref.read(otherProfileSourcesProvider).value ?? const <OtherProfileSource>[]) {
        if (other.id != profileId) continue;
        final url = other.coverFor(cover, size: NoteEditorTokens.coverSize);
        return url is CoverUrl ? url.url : null;
      }
      return cover is CoverUrl ? cover.url : null;
    }
    return ref.read(activeSourceProvider).value?.resolveCoverUrl(cover, size: NoteEditorTokens.coverSize);
  }

  /// One open at a time: a second tap while one is being looked up, or right
  /// after one opened (the new page is still coming up), does nothing.
  Future<void> _launch(BuildContext context, Future<NoteDestination?> Function() destination) async {
    final last = _openedAt;
    if (_opening || (last != null && DateTime.now().difference(last) < openCooldown)) return;
    _opening = true;
    try {
      final target = await destination();
      if (target == null || !context.mounted || !ref.mounted) return;
      _openedAt = DateTime.now();
      final focus = ref.read(scrapbookFocusRequestProvider.notifier);
      void go(BuildContext navigator) {
        switch (target) {
          case NoteAlbumScrapbook(:final albumId, :final focusTrack):
            focus.request(focusTrack ?? albumId);
            DetailRoutes.openAlbum(navigator, albumId);
          case NoteArtist(:final artistId, :final name):
            DetailRoutes.openArtist(navigator, artistId, name: name);
        }
      }

      final leave = NoteMentionLeave.maybeOf(context);
      if (leave != null) {
        leave(go);
      } else if (navigatorContextFrom(context) case final navigator?) {
        go(navigator);
      }
    } finally {
      _opening = false;
    }
  }

  /// Where a resolved mention goes; null for a song whose album can't be found.
  Future<NoteDestination?> destinationOf(MentionResolved resolved) async => switch (resolved.mention.kind) {
    MentionKind.album => NoteAlbumScrapbook(resolved.id),
    MentionKind.track => switch (await _albumOf(resolved.id)) {
      final album? => NoteAlbumScrapbook(album, focusTrack: resolved.id),
      null => null,
    },
    MentionKind.artist => NoteArtist(resolved.id, name: resolved.mention.title),
  };

  Future<LocalMentionResolver> _resolver() async {
    final source = await ref.read(activeSourceProvider.future);
    final store = await ref.read(memoryStoreProvider.future);
    if (source == null || store == null) return const LocalMentionResolver(account: null, names: null);
    MentionAccountsOnDevice accounts;
    try {
      accounts = await ref.read(mentionAccountsProvider.future);
    } catch (_) {
      accounts = MentionAccountsOnDevice.none;
    }
    final current = accounts.current;
    return LocalMentionResolver(
      account: current != null && current.profileId == store.profileId && current.provider == source.provider
          ? current
          : MentionAccount(store.profileId, source.provider),
      others: accounts.others,
      names: MemoryMentionNameLookup(
        store,
        links: TrackAlbumLinkStore.shared(ref.read(keyValueStoreProvider), store.profileId),
      ),
    );
  }

  /// A song's album: what Yoin's plays, notes or album answers know, else the service.
  Future<MediaId?> _albumOf(MediaId trackId) async {
    MediaId? mine(MediaId? album) => album != null && album.provider == trackId.provider ? album : null;
    final store = await ref.read(memoryStoreProvider.future);
    if (store != null) {
      for (final t in await store.trackPlays()) {
        if (t.trackId == trackId && mine(t.albumId) != null) return t.albumId;
      }
      for (final n in await store.songNotes()) {
        if (n.trackId == trackId && mine(n.albumId) != null) return n.albumId;
      }
      final link = (await TrackAlbumLinkStore.shared(
        ref.read(keyValueStoreProvider),
        store.profileId,
      ).links())[trackId];
      if (mine(link?.albumId) case final album?) return album;
    }
    try {
      final source = await ref.read(activeSourceProvider.future);
      return mine((await source?.trackLookup?.getTrack(trackId))?.albumId);
    } catch (_) {
      return null;
    }
  }
}

final noteMentionsProvider = NotifierProvider<NoteMentions, Map<MentionKey, bool>>(NoteMentions.new);
