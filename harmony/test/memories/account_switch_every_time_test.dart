// YOI-100: a mention in another account asks before every switch; Home's shelf and Memories ask once.
import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/memories/memories_ui_state.dart';
import 'package:yoin/memories/other_profiles.dart';
import 'package:yoin/platform/storage/stores.dart';

void main() {
  const owner = MemoryOtherProfile(id: 'p-spotify', name: 'Spotify', provider: MediaId.providerSpotify);

  Future<BuildContext> host(WidgetTester tester, InMemoryStore values) async {
    late BuildContext context;
    await tester.pumpWidget(
      ProviderScope(
        overrides: [keyValueStoreProvider.overrideWithValue(values)],
        child: MaterialApp(
          home: Builder(
            builder: (c) {
              context = c;
              return const SizedBox();
            },
          ),
        ),
      ),
    );
    return context;
  }

  testWidgets('should_askEveryTime_when_aMentionSwitches_evenOnceTheNoticeWasSeen', (tester) async {
    final values = InMemoryStore();
    await OtherProfilesNoticeStore(values).markSeen();
    final context = await host(tester, values);
    var switched = 0;

    unawaited(
      requestAccountSwitch(
        context,
        owner: owner,
        subject: 'Charm',
        purpose: AccountSwitchPurpose.openAlbum,
        everyTime: true,
        proceed: () => switched++,
      ),
    );
    await tester.pumpAndSettle();

    expect(find.byType(AccountSwitchNoticeSheet), findsOneWidget);
    expect(switched, 0, reason: 'nothing switches before it is confirmed');
  });

  testWidgets('should_goStraightThrough_once_theNoticeWasSeen_whenNotAMention', (tester) async {
    final values = InMemoryStore();
    await OtherProfilesNoticeStore(values).markSeen();
    final context = await host(tester, values);
    var switched = 0;

    await requestAccountSwitch(
      context,
      owner: owner,
      subject: 'Charm',
      purpose: AccountSwitchPurpose.openAlbum,
      proceed: () => switched++,
    );
    await tester.pumpAndSettle();

    expect(find.byType(AccountSwitchNoticeSheet), findsNothing);
    expect(switched, 1);
  });
}
