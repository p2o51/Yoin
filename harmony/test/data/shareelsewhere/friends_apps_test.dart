// The friends' music apps (Android FriendsAppsTest): their place in the panel's order, their tiles first whatever
// their state, the one-time question's rule, and the store's round trip.
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/shareelsewhere/friends_apps_store.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_models.dart';
import 'package:yoin/platform/storage/stores.dart';

const _apple = MusicLinkService.appleMusic;
const _qq = MusicLinkService.qqMusic;
const _netease = MusicLinkService.netEaseMusic;
const _tidal = MusicLinkService.tidal;
const _spotify = MusicLinkService.spotify;

const _subject = ShareSubject(kind: ShareKind.track, title: '夜に駆ける', artist: 'YOASOBI', sourceService: _spotify);

void main() {
  test('should_putFriendsAppsFirstInTheirOrder_when_listingServices', () {
    final all = MusicLinkService.values.toSet();
    expect(ShareElsewhereServices.forSubject(_subject, all, [_netease, _tidal]), [
      _netease,
      _tidal,
      _apple,
      _qq,
      MusicLinkService.deezer,
      MusicLinkService.amazonMusic,
      MusicLinkService.qobuz,
      MusicLinkService.lineMusic,
    ]);
    // A friend's app that is the subject's own service or switched off is left out, the rest keep their order.
    expect(ShareElsewhereServices.forSubject(_subject, {_apple, _qq, _netease}, [_spotify, _tidal, _qq]), [
      _qq,
      _apple,
      _netease,
    ]);
  });

  test('should_keepPanelOrder_when_noFriendsChosen', () {
    final all = MusicLinkService.values.toSet();
    expect(ShareElsewhereServices.forSubject(_subject, all), ShareElsewhereServices.forSubject(_subject, all, const []));
  });

  test('should_showFriendsTilesFirstWhateverTheirState', () {
    final state = ShareElsewhereState(
      subject: _subject,
      query: _subject.defaultQuery,
      slots: const [
        ServiceSlot(_qq, ServiceLoading()),
        ServiceSlot(
          _apple,
          ServiceFound([ShareCandidate(service: _apple, kind: ShareKind.track, title: '夜に駆ける', artist: 'YOASOBI', url: 'https://a')]),
        ),
        ServiceSlot(_netease, ServiceEmpty()),
      ],
      aggregate: const AggregateUnavailable(),
      friends: const {_qq},
    );
    expect(state.cards.map((s) => s.service), [_qq, _apple, _netease]);
    // Without friends: the panel's order, whatever each one found.
    expect(state.copyWith(friends: const {}).cards.map((s) => s.service), [_qq, _apple, _netease]);
  });

  test('should_askOnce_onlyAfterTheLanding_andNeverAfterAnAnswerOrSkip', () {
    const fresh = FriendsAppsState(loaded: true);
    // A fresh install mid-landing, or the landing on screen: no.
    expect(shouldAskFriendsApps(landingDone: false, landingShowing: false, store: fresh), isFalse);
    expect(shouldAskFriendsApps(landingDone: true, landingShowing: true, store: fresh), isFalse);
    // An existing install after the update: yes, once.
    expect(shouldAskFriendsApps(landingDone: true, landingShowing: false, store: fresh), isTrue);
    expect(
      shouldAskFriendsApps(landingDone: true, landingShowing: false, store: fresh.copyWith(promptSeen: true)),
      isFalse,
    );
    // Chosen in Settings before the page came: no.
    expect(
      shouldAskFriendsApps(landingDone: true, landingShowing: false, store: fresh.copyWith(apps: [_qq])),
      isFalse,
    );
  });

  test('should_keepPicksInOrderAndSeenFlag_when_storedAndReadBack', () async {
    final kv = InMemoryStore();
    final c = ProviderContainer(overrides: [keyValueStoreProvider.overrideWithValue(kv)]);
    addTearDown(c.dispose);
    final store = c.read(friendsAppsProvider.notifier);
    await store.ready();
    await store.toggle(_netease);
    await store.toggle(_tidal);
    await store.toggle(_qq);
    await store.toggle(_tidal);
    expect(c.read(friendsAppsProvider).apps, [_netease, _qq]);
    expect(kv.values[FriendsAppsStore.appsKey], 'NetEaseMusic,QQMusic');
    await store.markPromptSeen();

    final again = ProviderContainer(overrides: [keyValueStoreProvider.overrideWithValue(kv)]);
    addTearDown(again.dispose);
    again.read(friendsAppsProvider);
    await again.read(friendsAppsProvider.notifier).ready();
    expect(again.read(friendsAppsProvider).apps, [_netease, _qq]);
    expect(again.read(friendsAppsProvider).promptSeen, isTrue);
    expect(FriendsAppsStore.decode('Tidal,Nope,,Deezer'), [_tidal, MusicLinkService.deezer]);
  });
}
