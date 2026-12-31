# What comes back from another app to an Inbox picture

From an opened Inbox picture the listener goes to Google Lens, copies anything and comes back. Yoin sees by itself what
it is and puts it where it belongs: no question, no kind to choose, no page to confirm. Android (YOI-226), iOS (YOI-243)
and HarmonyOS (YOI-244) have this. iOS and HarmonyOS don't let an app read the clipboard by itself without asking, so there
it takes one tap more: the page sees that the clipboard changed and offers the system's Paste key.

## What it is

`:shared` decides: `YoinCopiedTextReader.read(text)`. Pass the clipboard's text **as it is, with its line breaks**.

| `kind` | when | what happens |
|---|---|---|
| `Songs` | a list of songs (also three or more short bare lines) | every song goes on the list, in order, together; links to an album, artist or playlist in the text stand beside them; links of its songs don't count |
| `Links` | a link, whatever stands around it | a song link (`isSong`) is a song; every other link stands beside the songs; an address Yoin doesn't know goes by its host |
| `Name` | one or two short lines | one song, looked for by these words; while the field for words is open it goes into the field |
| `Nothing` | else, or no text at all | nothing is put in; a short word says so (`inbox_image_no_song`) |

Lines about the list ("Here are 20 songs…"), headings, tables' heads and closing questions are no songs. A link is never
turned into songs.

## How it is read on iOS

iOS asks the listener each time an app reads the clipboard by itself, and doesn't tell the app whether they allowed it for
good. So Yoin doesn't read it. What it may know without a question is that the clipboard changed while they were away
(`changeCount`) and holds words or a link (`hasStrings`, `hasURLs`). Then the system's own Paste key stands on top of the
list, or in the field for words where the list isn't in sight; one press brings everything in, with no question and no
banner. Nothing copied: nothing is shown.

## Where it goes

- The list under the picture holds **only songs**. Between the keys and the list is one row, all in one shape (small
  cover, round for an artist; name; kind) for the texts and for the links that are no songs. It isn't there when empty.
- Tap on a link opens it; a long press has the menu: library (an album on an account's own service), Inbox, share, open in its
  service, remove. Tap on a text opens it line by line.
- A song already on the list isn't doubled: one the listener put there stays where it is, one Yoin read off the picture by
  itself is taken in by the text's own, also when it was found as another release of it ("First Love (Remastered 2014)").
- The same text copied again (blanks aside) is there already: it stays as the listener left it, lines left out or put right
  included; nothing is added, and `inbox_image_there` says so.
- The app's own prompt for a link in the clipboard stays away: the page has taken what was copied.
- Songs are there at once with title and artist as read, then each finds its song, as many at a time as the picture's
  own. Without a network they stay and are looked for later; so are the names and covers of links.
- One Undo takes the whole arrival back, the songs that were taken in included.
- While words are being chosen, lists and links still go on the list and count in Done. While one song is being put
  right, a list or a link ends that.

## The text stays known as one thing

The raw text is kept with the entry together with how its lines are read now, and each song knows the text it is from. The
page for it is the one pasted text has: every line as copied, with what it was taken for.

- `split(text, rule)`: all of it by another rule: automatic, title first, artist first, whole lines.
- `join(first, second, rule)`: two lines are one song. `line(line, rule)`: a line read by itself, after a cut.
- A line can be left out, taken although Yoin found no song in it, or have title and artist turned round.
- Afterwards only the songs that are new by it are looked for; the ones it no longer has go; the others keep what they
  were found as. With no line taken the text goes, with Undo.
- A song of the text removed from the list by itself unticks its line.

Android keeps this in `inbox_copied` (one row for each text or link), iOS in `copied.json` beside `inbox.json`; both in
`CopiedIntoPictures`. The tests: `YoinCopiedTextReaderTest`, `YoinAnswerListTest` (shared), `CopiedIntoPicturesTest`
(Android), `InboxCopiedTests` (iOS).
