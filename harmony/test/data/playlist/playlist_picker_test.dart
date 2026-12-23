// The Dart Add to playlist rules (lib/data/playlist/playlist_picker.dart)
// against :shared's own tests. :shared playlist/ has no golden JSON: this is
// shared/src/commonTest/kotlin/com/gpo/yoin/shared/playlist/PlaylistPickerTest.kt
// ported case for case, same names and same expectations, so a drift from
// Android, iOS and the Mac fails here. Change it only with the Kotlin side.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/playlist/playlist_picker.dart';

PickerPlaylist p(String id, {String? name, int? at, int index = 0}) => PickerPlaylist(id, name ?? id, at, index);

List<String> ids(List<PickerPlaylist> list) => [for (final x in list) x.id];

void main() {
  test('should_sortNewestChangeFirst_andUnknownTimesAfterInLibraryOrder_when_recent', () {
    final list = [
      p('a', at: null, index: 0),
      p('b', at: 100, index: 1),
      p('c', at: 300, index: 2),
      p('d', at: null, index: 3),
      p('e', at: 300, index: 4),
    ];
    expect(ids(PlaylistPickerOrder.sort(list, PlaylistPickerSort.recent)), ['c', 'e', 'b', 'a', 'd']);
  });

  test('should_sortByNameCaseBlind_withLibraryOrderTieBreak_when_alphabetical', () {
    final list = [
      p('1', name: 'beta', index: 0),
      p('2', name: 'Alpha', index: 1),
      p('3', name: 'alpha', index: 2),
      p('4', name: ' Gamma', index: 3),
    ];
    expect(ids(PlaylistPickerOrder.sort(list, PlaylistPickerSort.alphabetical)), ['2', '3', '1', '4']);
  });

  test('should_keepLibraryOrder_when_recentHasNoTimes', () {
    final list = [p('x', index: 0), p('y', index: 1), p('z', index: 2)];
    expect(PlaylistPickerOrder.hasTimes(list), isFalse);
    expect(ids(PlaylistPickerOrder.sort(list.reversed.toList(), PlaylistPickerSort.recent)), ['x', 'y', 'z']);
  });

  test('should_planAddsAndRemoves_when_rowsFlipped', () {
    final picks = const PlaylistPicks(holding: {'held': true, 'free': false})
        .toggle('held') // remove
        .toggle('free') // add
        .toggle('unknown'); // add (not known to hold it)
    final plan = picks.plan(order: ['unknown', 'free', 'held']);
    expect(plan.adds, ['unknown', 'free']);
    expect(plan.removes, ['held']);
    expect(picks.changeCount, 3);
    expect(picks.isPending('held'), isTrue);
    expect(picks.isOn('held'), isFalse);
  });

  test('should_dropTheChange_when_rowToggledBack', () {
    final picks = const PlaylistPicks(holding: {'a': true}).toggle('a').toggle('a');
    expect(picks.plan().isEmpty, isTrue);
    expect(picks.changeCount, 0);
    expect(picks.isOn('a'), isTrue);
  });

  test('should_forgetAStagedAdd_when_scanFindsItAlreadyThere', () {
    final picks = const PlaylistPicks().toggle('a').toggle('b').withHolding({'a': true, 'b': false});
    expect(picks.plan().adds, ['b']);
    expect(picks.isOn('a'), isTrue);
    expect(picks.isPending('a'), isFalse);
  });

  test('should_stageNewPlaylistsPreselected_dedupedCaseBlind_andCreateOldestFirst', () {
    final picks = const PlaylistPicks().stageCreate(' Runs ').stageCreate('runs').stageCreate('').stageCreate('Night');
    expect(picks.creates, ['Night', 'Runs']);
    expect(picks.plan().creates, ['Runs', 'Night']);
    expect(picks.changeCount, 2);
    expect(picks.unstageCreate('Night').creates, ['Runs']);
  });

  test('should_stageTheHeart_onlyWhenThereIsALikedRow', () {
    expect(const PlaylistPicks().toggleLiked().plan().like, isNull);
    const liked = PlaylistPicks(likedInitial: true);
    expect(liked.toggleLiked().plan().like, false);
    expect(liked.toggleLiked().toggleLiked().plan().like, isNull);
    expect(liked.likedOn, isTrue);
    expect(liked.toggleLiked().likedOn, isFalse);
  });

  test('should_putHeldPlaylistsInSavedIn_andEverythingMatchingInOthers_whenSearching', () {
    final sorted = [p('a', name: 'Road'), p('b', name: 'Night'), p('c', name: 'Road trip')];
    final picks = const PlaylistPicks(holding: {'b': true, 'c': false}).toggle('a');
    expect(picks.sections(sorted, ''), const PickerSections(['b'], ['a', 'c']));
    // A toggle never moves a row: "b" stays in Saved in after it is unticked.
    expect(picks.toggle('b').sections(sorted, ''), const PickerSections(['b'], ['a', 'c']));
    expect(picks.sections(sorted, 'road'), const PickerSections([], ['a', 'c']));
  });

  test('should_findAPlaylist_whateverTheWordOrderScriptOrPunctuation_whenSearching', () {
    final sorted = [p('a', name: '周杰倫 精選'), p('b', name: 'Don’t Stop'), p('c', name: 'Night')];
    const picks = PlaylistPicks();
    expect(picks.sections(sorted, '精选 周杰伦').others, ['a']);
    expect(picks.sections(sorted, "stop don't").others, ['b']);
  });

  test('should_summarizeLikeTheMac', () {
    expect(PlaylistEditSummary.of(const [], const []), isNull);
    expect(PlaylistEditSummary.of(const ['A'], const []), const PlaylistEditSummaryAdded('A', 0));
    expect(PlaylistEditSummary.of(const ['A', 'B', 'C'], const []), const PlaylistEditSummaryAdded('A', 2));
    expect(PlaylistEditSummary.of(const [], const ['B', 'C']), const PlaylistEditSummaryRemoved('B', 1));
    expect(PlaylistEditSummary.of(const ['A'], const ['B', 'C']), const PlaylistEditSummaryUpdated(3));
  });
}
