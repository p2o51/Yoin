# Open in Yoin on HarmonyOS: share target and clipboard

The feature itself is in [`docs/open-in-yoin.md`](../../docs/open-in-yoin.md#harmonyos). This page is the platform
side: what the share target and the clipboard use, and what is known only from the SDK until a device run.

## Share target

- `module.json5`: a second skill on EntryAbility, `actions: ["ohos.want.action.sendData"]` with `uris` for
  `general.text` and `general.hyperlink` (`scheme` is reserved by Share Kit; `maxFileSupported: 1`).
- `EntryAbility.onCreate` / `onNewWant` → `OpenInHost.deliverFrom(want)` (`ets/yoin/openin/OpenInPlugin.ets`):
  `systemShare.getSharedData(want)` → the first record's `content` (or a hyperlink record's `uri`) → Dart's
  `shared` on `yoin/open_in`. A cold start's text waits for Dart's `ready`.
- No separate "Open in Yoin" entry: a skill has no label of its own, so the panel shows Yoin.

## Clipboard: PasteButton over Flutter (owner 2026-12-03)

`getData` needs `ohos.permission.READ_PASTEBOARD` (restricted) unless the user taps the **PasteButton** security
control. Flutter can't draw ArkUI controls and flutter_ohos platform views aren't used in this app, so the button is
an ArkUI node in `pages/Index.ets`, stacked over `FlutterPage` (the same way `AppleMusicAuthView` is):

1. On each return to the front Dart calls `probe`: `getChangeCount()` (API 18) and `detectPatterns([Pattern.URL])`
   (API 13). Neither needs a permission nor reads the clip.
2. A new clip with a URL shows the Paste card. Its `PasteButtonSlot` reports its global rect (logical pixels, taken
   as vp) once the card has stopped moving; `showPaste` puts `x`, `y`, `height` and the card's colours in AppStorage
   (`yoinPasteActive`, `yoinPasteX`…), and Index draws `PasteButton({ icon: LINES, text: PASTE, buttonType: Capsule })`
   at `.position({x, y})`. `hidePaste` when the slot goes.
3. The tap's `PasteButtonOnClickResult.SUCCESS` allows one `getData()`; `getPrimaryText()` (else the first record's
   `toPlainText()`) goes to Dart's `pasted` (empty when refused or empty).

Spike result (2026-12-03, no device): every API above is in the installed SDK (DevEco 26, API 26 d.ts), and
`flutter build hap --debug` gets through `CompileArkTS` and `PackageHap` (signing is machine-local, so the unsigned HAP
is as far as a worktree goes). ArkTS warns on `getData()` that it needs `READ_PASTEBOARD`: that is the static check,
the PasteButton's grant is the documented way around it. To check on the Mate 70 Air / MateBook:

- the PasteButton lands exactly over the slot (vp = Flutter logical pixels; the 2in1 caption strip offsets nothing);
- security-control rules hold (not covered, contrast of primary / onPrimary, minimum size) so `SUCCESS` comes back;
- `detectPatterns` / `getChangeCount` stay silent (no "read clipboard" toast);
- the share panel lists Yoin for text and links from a browser and from QQ 音乐 / 网易云音乐 share sheets.
