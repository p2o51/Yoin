import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/about/song_about_store.dart';
import 'package:yoin/data/ai/ai_client.dart';
import 'package:yoin/data/ai/ai_settings.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/about_logic.dart';
import 'package:yoin/nowplaying/about_widgets.dart';
import 'package:yoin/nowplaying/now_playing_screen.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/platform/browser/url_opener.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../support/fake_ai_client.dart';
import '../support/link_fakes.dart';
import '../support/nowplaying_fakes.dart';

/// About's 「Genius ↗ Wikipedia ↗ WhoSampled ↗」 (YOI-154, YOI-169, Android AboutLinksTest): search links at the end of the review, and nowhere else.
SongAboutEntry _entry(String kind, String key, String? title, String answer) => SongAboutEntry(
  titleKey: 'harbour lights',
  artistKey: 'night qa band',
  albumKey: 'tide',
  titleDisplay: 'Harbour Lights',
  artistDisplay: 'Night QA Band',
  albumDisplay: 'Tide',
  kind: kind,
  entryKey: key,
  titleText: title,
  answerText: answer,
  createdAt: 1,
  updatedAt: 1,
);

final _review = _entry(SongAboutKinds.canonical, 'review', null, 'A song for the last bus.');
final _ask = _entry(SongAboutKinds.ask, 'who sampled it', 'Samples', 'Nobody sampled it yet.');
final _own = _entry(SongAboutKinds.own, 'own-1', 'Where I heard it', 'In a taxi.');

const _about = '''
[CREATION_TIME]1971[/CREATION_TIME]
[CREATION_LOCATION]N/A[/CREATION_LOCATION]
[LYRICIST]Joni Mitchell[/LYRICIST]
[COMPOSER]N/A[/COMPOSER]
[PRODUCER]Henry Lewy[/PRODUCER]
[REVIEW]A quiet record.[/REVIEW]''';

void main() {
  test('should_searchTitleAndFirstArtist_when_buildingTheUrl', () {
    // The same cases as `:shared` YoinGeniusLinkTest.
    expect(
      geniusSearchUrl('Harbour Lights', 'Night QA Band'),
      'https://genius.com/search?q=Harbour%20Lights%20Night%20QA%20Band',
    );
    expect(
      geniusSearchUrl('Karma Police (Remastered)', 'Radiohead feat. Someone'),
      'https://genius.com/search?q=Karma%20Police%20Radiohead',
    );
    expect(
      geniusSearchUrl('晴天', '周杰伦'),
      'https://genius.com/search?q=%E6%99%B4%E5%A4%A9%20%E5%91%A8%E6%9D%B0%E4%BC%A6',
    );
    expect(geniusSearchUrl('A&B+C', null), 'https://genius.com/search?q=A%26B%2BC');
    expect(geniusSearchUrl('(Intro)', ' '), 'https://genius.com/search?q=%28Intro%29');
    expect(geniusSearchUrl('  ', 'Radiohead'), isNull);
  });

  test('should_followTheSongsLanguage_when_linkingTheOtherSites', () {
    // The same cases as `:shared` YoinAboutLinksTest.
    List<String> urls(String title, String? artist, [String language = 'en']) => [
      for (final l in aboutLinks(title, artist, language)) l.url,
    ];
    const sunny = '%E6%99%B4%E5%A4%A9';
    const jay = '%E5%91%A8%E6%9D%B0%E4%BC%A6';
    expect(urls('Karma Police (Remastered)', 'Radiohead feat. Someone'), [
      'https://genius.com/search?q=Karma%20Police%20Radiohead',
      'https://en.wikipedia.org/w/index.php?search=Karma%20Police%20Radiohead',
      'https://www.whosampled.com/search/?q=Karma%20Police%20Radiohead',
    ]);
    expect(urls('Karma Police', 'Radiohead', 'zh')[1], startsWith('https://zh.wikipedia.org/'));
    expect(urls('晴天', '周杰伦').skip(1), [
      'https://zh.wikipedia.org/w/index.php?search=$sunny%20$jay',
      'https://www.whosampled.com/search/?q=$sunny',
    ]);
    expect(urls('晴天', 'Jay Chou')[2], 'https://www.whosampled.com/search/?q=$sunny%20Jay%20Chou');
    for (final (title, artist) in [('夜に駆ける', 'YOASOBI'), ('感電', 'ヨルシカ'), ('봄날', 'BTS')]) {
      expect(urls(title, artist)[1], startsWith('https://en.wikipedia.org/'), reason: title);
    }
    expect(aboutLinks('Karma Police', 'Radiohead', 'zh').map((l) => l.name), ['Genius', '维基百科', 'WhoSampled']);
    expect(aboutLinks('  ', 'Radiohead', 'en'), isEmpty);
  });

  test('should_keepTheAddress_when_itIsParsedToOpen', () {
    final url = geniusSearchUrl('A&B+C (Intro) x', '周杰伦')!;
    expect(Uri.parse(url).queryParameters['q'], 'A&B+C (Intro) x 周杰伦');
  });

  Future<int> pane(WidgetTester tester, AboutUiState state, {bool link = true}) async {
    var opened = 0;
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: AboutPane(
            state: state,
            onRetry: () {},
            onOpenSettings: () {},
            links: link ? aboutLinks('Harbour Lights', 'Night QA Band', 'en') : const [],
            onOpenLink: (_) => opened++,
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    final shown = find.text('Genius ↗');
    if (shown.evaluate().length == 1) {
      await tester.tap(shown);
      await tester.pumpAndSettle();
    }
    expect(opened, shown.evaluate().length);
    return shown.evaluate().length;
  }

  testWidgets('should_linkOnceUnderTheReview_when_aboutIsWritten', (tester) async {
    expect(await pane(tester, AboutReady([_review, _ask, _own])), 1);
    final link = tester.getRect(find.text('Genius ↗'));
    final review = tester.getRect(find.text('A song for the last bus.', findRichText: true));
    expect(link.top - review.bottom, 8);
    expect(link.left, review.left);
    expect(link.top, lessThan(tester.getTopLeft(find.text('Samples')).dy));
    final theme = Theme.of(tester.element(find.text('Genius ↗')));
    final style = tester.widget<Text>(find.text('Genius ↗')).style!;
    expect(style.color, theme.colorScheme.primary);
    expect(style.fontSize, theme.textTheme.labelLarge!.fontSize);
  });

  testWidgets('should_keepTheSectionsHeight_when_theLinkIsThere', (tester) async {
    await pane(tester, AboutReady([_review]), link: false);
    final plain = tester.getSize(find.byType(AboutParagraphSection)).height;
    await pane(tester, AboutReady([_review]));
    final linked = tester.getSize(find.byType(AboutParagraphSection)).height;
    // Only the link's line and the gap over it.
    expect(linked - plain, 8 + tester.getSize(find.text('Genius ↗')).height);
  });

  testWidgets('should_hideTheLink_when_thereIsNoReview', (tester) async {
    expect(await pane(tester, AboutReady([_ask, _own])), 0);
    expect(find.text('Nobody sampled it yet.', findRichText: true), findsOneWidget);
    for (final state in const <AboutUiState>[AboutIdle(), AboutKeyMissing(), AboutError('No network')]) {
      expect(await pane(tester, state), 0, reason: '$state');
    }
  });

  testWidgets('should_hideTheLink_when_thereIsNoTitleToSearch', (tester) async {
    expect(await pane(tester, AboutReady([_review]), link: false), 0);
    expect(find.text('A song for the last bus.', findRichText: true), findsOneWidget);
  });

  // The fade at the foot goes once the page is at its end: the page must stay there, link in reach.
  for (final link in [true, false]) {
    testWidgets('should_stayAtTheEnd_when_aLongAboutIsScrolledDown (link: $link)', (tester) async {
      final long = _entry(SongAboutKinds.canonical, 'review', null, 'A song for the last bus. ' * 60);
      var opened = 0;
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: AboutPane(
              state: AboutReady([long]),
              onRetry: () {},
              onOpenSettings: () {},
              links: link ? aboutLinks('Harbour Lights', 'Night QA Band', 'en') : const [],
            onOpenLink: (_) => opened++,
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
      await tester.drag(find.byType(AboutPane), const Offset(0, -6000));
      await tester.pumpAndSettle();
      final position = tester.state<ScrollableState>(find.byType(Scrollable)).position;
      expect(position.pixels, greaterThan(0));
      expect(position.extentAfter, 0);
      if (link) {
        await tester.tap(find.text('Genius ↗'));
        expect(opened, 1);
      }
    });
  }

  testWidgets('should_openGeniusInTheBrowser_when_theLinkIsTappedInNowPlaying', (tester) async {
    tester.view.physicalSize = const Size(412, 892);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final kv = InMemoryStore();
    final secrets = InMemoryStore();
    await AiSettingsStore(kv, secrets).write(const AiSettings(provider: AiProvider.qwen, qwenKey: 'q'));
    final opener = RecordingUrlOpener();
    final track = Track(
      id: MediaId.subsonic('t0'),
      title: 'Blue',
      artist: 'Joni, Friends',
      album: 'Blue',
      durationSec: 200,
      genre: 'Folk',
    );
    final controller = NowPlayingOverlayController(vsync: tester);
    addTearDown(controller.dispose);
    controller.window = const YoinWindowInfo(412, 892);
    controller.height = 892;
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          ...nowPlayingOverrides(controller: NowPlayingFakeController(playingState([track]))),
          upNextPrefetchDelayProvider.overrideWithValue(Duration.zero),
          keyValueStoreProvider.overrideWithValue(kv),
          secretStoreProvider.overrideWithValue(secrets),
          aiClientProvider.overrideWithValue(FakeAiClient(reply: _about)),
          urlOpenerProvider.overrideWithValue(opener),
        ],
        child: MaterialApp(
          home: Material(
            child: NowPlayingOverlayScope(
              controller: controller,
              child: NowPlayingScreen(controller: controller),
            ),
          ),
        ),
      ),
    );
    controller.openPlayer();
    await tester.pumpAndSettle();
    await tester.tap(find.text('About'));
    await tester.pumpAndSettle();
    // The small window only reads: no link there.
    expect(find.text('Genius ↗'), findsNothing);
    controller.expandStage();
    await tester.pumpAndSettle();
    await tester.tap(find.text('Genius ↗'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('WhoSampled ↗'));
    await tester.pumpAndSettle();
    expect(opener.opened.map((u) => '$u'), [
      'https://genius.com/search?q=Blue%20Joni',
      'https://www.whosampled.com/search/?q=Blue%20Joni',
    ]);
  });
}
