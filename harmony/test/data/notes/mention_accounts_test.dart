// YOI-94: a mention picked from another account's library names that account
// (`acc`) and resolves to it. Mirrors :shared MentionAccountsTest.kt case for case.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/notes/mention_resolver.dart';
import 'package:yoin/data/notes/note_markup.dart';

const _home = MentionAccount('p-home', 'subsonic', key: 's-home');
const _studio = MentionAccount('p-studio', 'subsonic', key: 's-studio');
const _spotify = MentionAccount('p-spotify', 'spotify');

NoteMention _track(String provider, String id, [String? account]) => NoteMention(
  kind: MentionKind.track,
  provider: provider,
  id: id,
  title: 'Andromeda',
  artist: 'Weyes Blood',
  album: 'Titanic Rising',
  account: account,
);

void main() {
  test('should_writeAndReadTheAccount_afterTheNames', () {
    final mention = _track('subsonic', 'tr-1', 's-studio');
    final link = NoteMarkup.serializeMention(mention);

    expect(link, '[@Andromeda](yoin:track/subsonic:tr-1?a=Weyes%20Blood&al=Titanic%20Rising&acc=s-studio)');
    expect(NoteMarkup.mentions(link), [mention]);
    expect(NoteMarkup.serialize(NoteMarkup.parse(link)), link);
  });

  test('should_writeTheAccountAlone_when_theMentionHasNoNames', () {
    final artist = NoteMention(
      kind: MentionKind.artist,
      provider: 'subsonic',
      id: 'ar 1',
      title: '苏打绿',
      account: 'sync/1 2',
    );
    final link = NoteMarkup.serializeMention(artist);

    expect(link, '[@苏打绿](yoin:artist/subsonic:ar%201?acc=sync%2F1%202)');
    expect(NoteMarkup.mentions(link).single.account, 'sync/1 2');
  });

  test('should_readOldMentionsAsBefore_withNoAccount', () {
    const old = '像 [@Andromeda](yoin:track/applemusic:1445555555?a=Weyes%20Blood&al=Titanic%20Rising) 那样';
    final mention = NoteMarkup.mentions(old).single;

    expect(mention.account, isNull);
    expect(NoteMarkup.serialize(NoteMarkup.parse(old)), old);
  });

  test('should_readABlankAccountAsNone', () {
    expect(NoteMarkup.mentions('[@X](yoin:track/subsonic:1?acc=%20&a=A)').single.account, isNull);
    expect(NoteMarkup.mentions('[@X](yoin:track/subsonic:1?acc=)').single.account, isNull);
  });

  test('should_keepTheNamesAndDropTheAccount_when_aTransferPointsTheMentionAtAnotherAccount', () {
    final text = '听 ${NoteMarkup.serializeMention(_track('subsonic', 'tr-1', 's-home'))}';
    final moved = NoteMarkup.rewriteMentionRefs(text, {
      const MentionRef(MentionKind.track, 'subsonic', 'tr-1'): const MentionRef(MentionKind.track, 'spotify', 'sp-1'),
    });

    final mention = NoteMarkup.mentions(moved).single;
    expect(mention.provider, 'spotify');
    expect(mention.id, 'sp-1');
    expect(mention.account, isNull);
    expect(mention.artist, 'Weyes Blood');
    // mapped onto itself: the text stays exactly as written, account and all
    const same = MentionRef(MentionKind.track, 'subsonic', 'tr-1');
    expect(NoteMarkup.rewriteMentionRefs(text, {same: same}), text);
  });

  test('should_trustTheId_when_theMentionNamesThisAccountOrNone', () {
    expect(MentionAccounts.idFits(_track('subsonic', 'tr-1', 's-home'), _home), isTrue);
    expect(MentionAccounts.idFits(_track('subsonic', 'tr-1'), _home), isTrue);
    expect(MentionAccounts.idFits(_track('subsonic', 'tr-1', 's-studio'), _home), isFalse);
    expect(MentionAccounts.idFits(_track('spotify', 'sp-1'), _home), isFalse);
    // this account's key unknown: the id is trusted as before
    expect(
      MentionAccounts.idFits(_track('subsonic', 'tr-1', 's-studio'), const MentionAccount('p', 'subsonic')),
      isTrue,
    );
  });

  test('should_trustAGlobalId_onAnyAccountOfItsService', () {
    const otherSpotify = MentionAccount('p-2', 'spotify', key: 'sync-2');
    const apple = MentionAccount('p', 'applemusic', key: 'sync-2');
    expect(MentionAccounts.idFits(_track('spotify', 'sp-1', 'sync-1'), otherSpotify), isTrue);
    expect(MentionAccounts.idFits(_track('applemusic', '1445', 'sync-1'), apple), isTrue);
    expect(MentionAccounts.idFits(_track('applemusic', 'library:l.x', 'sync-1'), apple), isFalse);
    expect(MentionAccounts.idFits(_track('applemusic', 'i.abc', 'sync-1'), apple), isFalse);
    expect(MentionAccounts.idFits(_track('applemusic', 'l.abc', 'sync-1'), apple), isFalse);
    expect(MentionAccounts.idIsGlobal('subsonic', '1'), isFalse);
  });

  test('should_findTheAccountTheMentionNames_amongTheOthers', () {
    const others = [_home, _studio, _spotify];

    expect(MentionAccounts.owner(_track('subsonic', 'tr-1', 's-studio'), others), _studio);
    // an old Subsonic mention could be any server's: no owner
    expect(MentionAccounts.owner(_track('subsonic', 'tr-1'), others), isNull);
    // a key no account here has
    expect(MentionAccounts.owner(_track('subsonic', 'tr-1', 's-gone'), others), isNull);
    // a global id: any account of its service
    expect(MentionAccounts.owner(_track('spotify', 'sp-1'), others), _spotify);
    expect(MentionAccounts.owner(_track('spotify', 'sp-1', 'sync-elsewhere'), others), _spotify);
  });
}
