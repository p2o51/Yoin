// Android OpenInCoordinatorTest + OpenInServiceSwitchTest.
import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/music_link_resolver.dart';
import 'package:yoin/data/openin/open_in_coordinator.dart';
import 'package:yoin/data/openin/open_in_routing.dart';
import 'package:yoin/data/openin/open_in_settings.dart';
import 'package:yoin/data/profile/profile.dart';
import 'package:yoin/data/profile/profile_repository.dart';
import 'package:yoin/platform/storage/stores.dart';

class _FakeLookup implements MusicLinkLookup {
  final resolved = <String, MusicLink?>{};
  final meta = <String, MusicLinkMetadata?>{};
  Completer<MusicLinkMetadata?>? gate;
  int metadataCalls = 0;

  @override
  Future<MusicLink?> resolve(MusicLink link) async =>
      link.needsRedirectResolution ? resolved[link.url] : link;

  @override
  Future<MusicLinkMetadata?> metadata(MusicLink link) async {
    metadataCalls++;
    final g = gate;
    if (g != null) return g.future;
    return meta[link.key];
  }
}

const _nav = SubsonicCredentials(baseUrl: 'https://home.test', username: 'ann', password: 'p');
const _am = AppleMusicCredentials(endpoint: 'https://token.test/token', musicUserToken: 'mut');

void main() {
  late InMemoryStore store;
  late ProfileRepository repo;
  late _FakeLookup lookup;
  late ProviderContainer c;
  late List<OpenInRequest> requests;

  final appleSong = MusicLinkParser.parse('https://music.apple.com/us/album/after-hours/1499378108?i=1499378615')!;
  final spotifyTrack = MusicLinkParser.parse('https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b')!;
  final tidalAlbum = MusicLinkParser.parse('https://tidal.com/album/the-ascension/147569387/u')!;
  final short = MusicLinkParser.parse('https://spotify.link/ZbMi8QkTZDb')!;
  const blinding = MusicLinkMetadata(kind: MusicLinkKind.track, title: 'Blinding Lights', artist: 'The Weeknd');

  Future<void> settle() async {
    for (var i = 0; i < 30; i++) {
      await Future<void>.delayed(Duration.zero);
    }
  }

  Future<Profile> addNav() =>
      repo.add(provider: MediaId.providerSubsonic, displayName: 'Navidrome', credentials: _nav);
  Future<Profile> addAm() =>
      repo.add(provider: MediaId.providerAppleMusic, displayName: 'Apple Music', credentials: _am);

  setUp(() {
    store = InMemoryStore();
    repo = ProfileRepository(store, store);
    lookup = _FakeLookup();
    c = ProviderContainer(
      overrides: [
        keyValueStoreProvider.overrideWithValue(store),
        secretStoreProvider.overrideWithValue(store),
        musicLinkLookupProvider.overrideWithValue(lookup),
      ],
    );
    requests = [];
    c.read(openInCoordinatorProvider.notifier).requests.listen(requests.add);
  });

  tearDown(() => c.dispose());

  OpenInCoordinator coordinator() => c.read(openInCoordinatorProvider.notifier);
  OpenInPrompt? prompt() => c.read(openInCoordinatorProvider);

  test('should_showRichHitPrompt_when_activeAccountMatchesLinkService', () async {
    await addNav();
    await addAm(); // active
    lookup.meta[appleSong.key] = blinding;

    expect(await coordinator().offerClipboard(appleSong), isTrue);
    await settle();

    expect(prompt()!.target, isA<OpenInHit>());
    expect(prompt()!.metadata, blinding);
    expect(prompt()!.fromShare, isFalse);
  });

  test('should_defaultToCurrentAccount_and_listAllProfilesInPrompt_when_multipleProfilesExist', () async {
    final nav = await addNav();
    final am = await addAm();
    await repo.setActive(nav.id);

    await coordinator().offerClipboard(appleSong);
    await settle();

    expect(prompt()!.target, OpenInFound(nav.id, 'Navidrome', MediaId.providerSubsonic));
    expect(prompt()!.accounts.map((a) => (a.profileId, a.isCurrent, a.directOpen)), [
      (nav.id, true, false),
      (am.id, false, true),
    ]);
  });

  test('should_offerNothing_when_thereIsNoAccountYet', () async {
    expect(await coordinator().offerClipboard(appleSong), isFalse);
    expect(prompt(), isNull);
  });

  test('should_followShortLink_when_promptIsFilled', () async {
    await addNav();
    lookup.resolved[short.url] = spotifyTrack;

    await coordinator().offerClipboard(short);
    expect(prompt()!.resolved, isFalse);
    await settle();

    expect(prompt()!.link, spotifyTrack);
    expect(prompt()!.resolved, isTrue);
  });

  test('should_requestHitOpen_when_hitPromptIsAccepted', () async {
    final am = await addAm();
    await coordinator().offerClipboard(appleSong);
    await settle();

    await coordinator().accept();
    await settle();

    expect(prompt(), isNull);
    final open = requests.single as OpenInOpenHit;
    expect(open.link, appleSong);
    expect(open.target.profileId, am.id);
  });

  test('should_searchTargetOnChosenProfile_when_acceptProfileSwitchesAccount', () async {
    final nav = await addNav();
    await addAm(); // active: a hit
    lookup.meta[appleSong.key] = blinding;
    await coordinator().offerClipboard(appleSong);
    await settle();

    await coordinator().acceptProfile(nav.id);
    await settle();

    final search = requests.single as OpenInSearchTarget;
    expect(search.target.profileId, nav.id);
    expect(search.query, 'Blinding Lights The Weeknd');
    expect(search.metadata, blinding);
  });

  test('should_requestHitOnChosenProfile_when_acceptProfilePicksMatchingAccount', () async {
    final am = await addAm();
    final nav = await addNav(); // active: found
    expect((await repo.activeProfile())!.id, nav.id);
    await coordinator().offerClipboard(appleSong);
    await settle();

    await coordinator().acceptProfile(am.id);
    await settle();

    expect((requests.single as OpenInOpenHit).target.profileId, am.id);
  });

  test('should_searchTargetNotPlayback_when_foundPromptIsAccepted', () async {
    await addAm();
    lookup.meta[spotifyTrack.key] = blinding;
    await coordinator().offerClipboard(spotifyTrack);
    await settle();
    expect(prompt()!.target, isA<OpenInFound>());

    await coordinator().accept();
    await settle();

    final search = requests.single as OpenInSearchTarget;
    expect(search.query, 'Blinding Lights The Weeknd');
    expect(search.unresolvedLink, isNull);
  });

  test('should_fallBackToUrlSlug_when_metadataIsMissingOnAccept', () async {
    await addNav();
    await coordinator().offerClipboard(tidalAlbum);
    await settle();

    await coordinator().accept();
    await settle();

    final search = requests.single as OpenInSearchTarget;
    expect(search.query, 'the ascension');
    expect(search.metadata, isNull);
  });

  test('should_carryUnresolvedLink_when_foundLinkHasNoMetadataOrSlug', () async {
    await addNav();
    final deezer = MusicLinkParser.parse('https://www.deezer.com/track/4034974241')!;
    await coordinator().offerClipboard(deezer);
    await settle();

    await coordinator().accept();
    await settle();

    final search = requests.single as OpenInSearchTarget;
    expect(search.query, '');
    expect(search.unresolvedLink, deezer);
  });

  test('should_reuseInFlightMetadataLookup_when_acceptedBeforeFillCompletes', () async {
    await addNav();
    lookup.gate = Completer();
    await coordinator().offerClipboard(spotifyTrack);
    await settle();
    expect(lookup.metadataCalls, 1);

    final accepted = coordinator().accept();
    await settle();
    lookup.gate!.complete(blinding);
    await accepted;
    await settle();

    expect(lookup.metadataCalls, 1);
    expect((requests.single as OpenInSearchTarget).query, 'Blinding Lights The Weeknd');
  });

  test('should_clearPrompt_when_dismissed', () async {
    await addNav();
    await coordinator().offerClipboard(spotifyTrack);
    coordinator().dismiss();
    expect(prompt(), isNull);
  });

  test('should_showPromptCardWithAccounts_when_sharedTextHoldsALink', () async {
    await addNav();
    await addAm();
    await coordinator().offerShared('Listen: https://music.apple.com/us/album/after-hours/1499378108?i=1499378615 !');
    await settle();

    expect(prompt()!.fromShare, isTrue);
    expect(prompt()!.target, isA<OpenInHit>());
    expect(prompt()!.accounts, hasLength(2));
    expect(requests, isEmpty);
  });

  test('should_notFallbackSilently_when_acceptProfileTargetsRemovedAccount', () async {
    await addNav();
    await coordinator().offerClipboard(spotifyTrack);
    await settle();

    await coordinator().acceptProfile('gone');
    await settle();

    expect(requests, isEmpty);
  });

  test('should_searchLibrary_when_sharedTextHasNoMusicLink', () async {
    await addNav();
    await coordinator().offerShared('  Blinding   Lights\nThe Weeknd ');
    await settle();
    expect((requests.single as OpenInSearchLibrary).query, 'Blinding Lights The Weeknd');
  });

  test('should_letARebuiltHostListenAgain_when_theShellsChromeIsBuiltTwice', () async {
    // A HarmonyOS PC window's caption turning on rebuilds the app's chrome, so the Open in host listens a second
    // time; a single-subscription stream threw "already been listened to" and grey-screened the app (12-15).
    final again = <OpenInRequest>[];
    final sub = coordinator().requests.listen(again.add);
    await addNav();
    await coordinator().offerShared('Blinding Lights The Weeknd');
    await settle();
    expect((again.single as OpenInSearchLibrary).query, 'Blinding Lights The Weeknd');
    await sub.cancel();
  });

  test('should_searchTheRestOfTheText_when_sharedShortLinkLeadsNowhere', () async {
    await addNav();
    await coordinator().offerShared('Mr. Brightside - The Killers https://spotify.link/ZbMi8QkTZDb');
    await settle();
    expect(prompt(), isNull);
    expect((requests.single as OpenInSearchLibrary).query, 'Mr. Brightside - The Killers');
  });

  test('should_notOfferTheClipboardLink_when_itsServiceIsOff', () async {
    await addNav();
    await c.read(openInSettingsProvider.notifier).setServiceEnabled(MusicLinkService.spotify, false);

    expect(await coordinator().offerClipboard(spotifyTrack), isFalse);
    expect(prompt(), isNull);
  });

  test('should_leaveALinkAloneAndSearchTheRest_when_itsServiceIsTurnedOff', () async {
    await addNav();
    await c.read(openInSettingsProvider.notifier).setServiceEnabled(MusicLinkService.deezer, false);

    await coordinator().offerShared('Espresso https://www.deezer.com/track/4034974241');
    await settle();

    expect(prompt(), isNull);
    expect((requests.single as OpenInSearchLibrary).query, 'Espresso');
  });

  test('should_offerTheLink_when_onlyOtherServicesAreOff', () async {
    await addNav();
    await c.read(openInSettingsProvider.notifier).setServiceEnabled(MusicLinkService.tidal, false);

    expect(await coordinator().offerClipboard(spotifyTrack), isTrue);
  });

  test('should_keepSwitchesAcrossLaunches_when_settingsAreStored', () async {
    final settings = c.read(openInSettingsProvider.notifier);
    await settings.setServiceEnabled(MusicLinkService.qqMusic, false);
    await settings.setClipboardEnabled(false);

    final again = ProviderContainer(overrides: [keyValueStoreProvider.overrideWithValue(store)]);
    addTearDown(again.dispose);
    again.read(openInSettingsProvider);
    await again.read(openInSettingsProvider.notifier).ready();
    final state = again.read(openInSettingsProvider);

    expect(state.clipboardEnabled, isFalse);
    expect(state.isServiceEnabled(MusicLinkService.qqMusic), isFalse);
    expect(state.enabledCount, MusicLinkService.values.length - 1);
    expect(store.values[OpenInSettings.disabledServicesKey], '["QQMusic"]');
  });

  test('should_keepOnlyAHash_when_rememberingALink', () {
    final hash = openInLinkHash(spotifyTrack.key);
    expect(hash, hasLength(64));
    expect(hash, isNot(contains('0VjIjW4GlUZAMYd2vXMi3b')));
  });
}
