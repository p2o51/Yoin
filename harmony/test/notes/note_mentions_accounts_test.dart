// YOI-94: a mention names the account its id belongs to (`acc`, Android
// AccountKeys) and one another account on this device owns stays tappable.
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/notes/note_markup.dart';
import 'package:yoin/data/profile/profile.dart';
import 'package:yoin/data/profile/profile_repository.dart';
import 'package:yoin/data/sync/identity/account_fingerprints.dart';
import 'package:yoin/data/sync/identity/account_keys.dart';
import 'package:yoin/library/library_cells.dart';
import 'package:yoin/notes/editor/mention_picker.dart';
import 'package:yoin/notes/note_mentions.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/tokens.dart';

import '../support/library_fake_source.dart';

const _home = SubsonicCredentials(baseUrl: 'https://home.test', username: 'ann', password: 'p');
// Android's own vector (canonical_json_test): this server and user mint s-e7bf3b718c59d1eaa3f6b859.
const _studio = SubsonicCredentials(
  baseUrl: 'https://Music.Example.com:4533/navidrome/',
  username: ' Alice ',
  password: 'p',
);
const _studioKey = 's-e7bf3b718c59d1eaa3f6b859';

/// The studio account's server, built for one search and let go.
class _StudioSource extends LibraryFakeSource {
  _StudioSource()
    : super(
        searchResults: SearchResults(
          tracks: [LibraryFixtures.track('tr-9', albumId: 'al-9')],
          albums: [Album(id: MediaId.subsonic('al-9'), name: 'Bloom', coverArt: const CoverSourceRelative('c-al'))],
          playlists: [Playlist(id: MediaId.subsonic('pl'), name: 'Mix')],
        ),
      );

  bool disposed = false;

  @override
  void dispose() => disposed = true;
}

void main() {
  late InMemoryStore values;
  late ProfileRepository repo;
  late ProviderContainer container;
  late Profile home;
  late Profile studio;
  _StudioSource studioSource = _StudioSource();

  setUp(() async {
    values = InMemoryStore();
    repo = ProfileRepository(values, values);
    studio = await repo.add(provider: MediaId.providerSubsonic, displayName: 'alice', credentials: _studio);
    home = await repo.add(provider: MediaId.providerSubsonic, displayName: 'ann', credentials: _home);
    await repo.setActive(home.id);
    container = ProviderContainer(
      overrides: [
        keyValueStoreProvider.overrideWithValue(values),
        secretStoreProvider.overrideWithValue(values),
        activeSourceProvider.overrideWith(
          (ref) async => LibraryFakeSource()..searchResults = SearchResults(tracks: [LibraryFixtures.track('t1')]),
        ),
        memoryStoreProvider.overrideWith((ref) async => MemoryStore(InMemoryStore(), profileId: home.id)),
        // No sync binding here: each key is the Subsonic fingerprint's (Android AccountKeys.of unbound).
        musicSourceFactoryProvider.overrideWithValue((_) => studioSource = _StudioSource()),
        mentionAccountKeyProvider.overrideWithValue(
          (profile) => AccountKeys(binding: (_) async => null, credentials: repo.credentials).of(profile),
        ),
      ],
    );
    addTearDown(container.dispose);
    await container.read(activeSourceProvider.future);
  });

  test('should_keyEachAccountAsAndroidDoes_when_listingTheAccountsOnThisDevice', () async {
    final accounts = await container.read(mentionAccountsProvider.future);

    expect(accounts.current?.profileId, home.id);
    expect(
      accounts.current?.key,
      AccountFingerprints.deterministicId(AccountFingerprints.subsonic('https://home.test', 'ann')!),
    );
    expect(accounts.others.single.profileId, studio.id);
    expect(accounts.others.single.key, _studioKey);
    expect(accounts.faces[studio.id]?.name, 'Alice');
    expect([for (final a in accounts.all) a.profileId], [studio.id, home.id], reason: "the device's order");
    expect(accounts.owner(home.id), isNull, reason: 'the account in use is no account to switch to');
  });

  test('should_drawAnotherAccountsMentionAsTappable_and_anUnknownOneAsText', () async {
    await container.read(mentionAccountsProvider.future);
    final notes = container.read(noteMentionsProvider.notifier);
    final old = NoteMarkup.mentions('[@Old](yoin:track/subsonic:t1)').single;
    final theirs = NoteMarkup.mentions('[@Theirs](yoin:track/subsonic:t1?acc=$_studioKey)').single;
    final gone = NoteMarkup.mentions('[@Gone](yoin:track/subsonic:t1?acc=s-gone)').single;

    expect(notes.isResolved(old), isTrue, reason: 'a mention naming no account is trusted here, as before');
    expect(notes.isResolved(theirs), isFalse, reason: 'asked in the background first');
    expect(notes.isResolved(gone), isFalse);
    for (var i = 0; i < 20 && container.read(noteMentionsProvider).length < 2; i++) {
      await Future<void>.delayed(const Duration(milliseconds: 10));
    }

    expect(notes.isResolved(theirs), isTrue, reason: 'the studio account has it: it opens there');
    expect(notes.isResolved(gone), isFalse, reason: 'no account here has that key');
  });

  test('should_offerEveryAccountWithItsKey_when_thePickerAsks', () async {
    final accounts = await container.read(mentionPickerSourceProvider).accounts();

    expect(
      [for (final a in accounts) (a.profileId, a.key, a.isActive)],
      [
        (studio.id, _studioKey, false),
        (home.id, (await container.read(mentionAccountsProvider.future)).current!.key, true),
      ],
    );
  });

  test('should_searchTheAccountInUseThroughItsSource_andAnotherThroughOneBuiltForIt', () async {
    final picker = container.read(mentionPickerSourceProvider);
    final mine = await picker.search(home.id, 'song');
    expect(mine.tracks.single.id, MediaId.subsonic('t1'));
    expect(mine.tracks.single.coverArt, isNull, reason: "the account in use's covers resolve as Library's do");
    expect(studioSource.searches, isEmpty);

    final theirs = await picker.search(studio.id, 'tide');
    expect(studioSource.searches, ['tide']);
    expect(theirs.playlists, isEmpty, reason: "a note can't name a playlist");
    expect(
      theirs.tracks.single.coverArt,
      const CoverUrl('https://covers.test/al-9?size=$libraryCoverRequestSize'),
      reason: "the borrowed source is gone after: its covers come as URLs (a song's from its album)",
    );
    expect(theirs.albums.single.coverArt, const CoverUrl('https://covers.test/c-al?size=$libraryCoverRequestSize'));
    expect(studioSource.disposed, isTrue);
  });

  test('should_listWhatTheAccountPlayedLately_when_theQueryIsBlank', () async {
    await MemoryStore.shared(
      values,
      studio.id,
    ).recordTrackPlay(LibraryFixtures.track('s1', album: 'Bloom', albumId: 'al-b', artist: 'Beach House'), atMs: 5);
    final recent = await container.read(mentionPickerSourceProvider).search(studio.id, '  ');

    expect([for (final t in recent.tracks) t.title], ['Song s1']);
    expect(recent.albums.single.name, 'Bloom');
    expect(studioSource.searches, isEmpty, reason: 'played lately is Yoin\'s own log');
  });

  test('should_drawAnotherAccountsMentionWithThatAccountsCover', () async {
    // YOI-100: the studio account played it; its cover id is made into a URL on the studio's own server.
    await MemoryStore.shared(values, studio.id).recordTrackPlay(
      Track(id: MediaId.subsonic('tr-7'), title: 'Low Tide', coverArt: const CoverSourceRelative('c-7'), durationSec: 200),
      atMs: 5,
    );
    await container.read(mentionAccountsProvider.future);
    final notes = container.read(noteMentionsProvider.notifier);
    final theirs = NoteMarkup.mentions('[@Low Tide](yoin:track/subsonic:tr-7?acc=$_studioKey)').single;

    expect(notes.artworkUrl(theirs), isNull, reason: 'asked in the background first');
    String? url;
    for (var i = 0; i < 50 && url == null; i++) {
      await Future<void>.delayed(const Duration(milliseconds: 10));
      url = notes.artworkUrl(theirs);
    }

    expect(url, 'https://covers.test/c-7?size=${NoteEditorTokens.coverSize}');
  });
}
