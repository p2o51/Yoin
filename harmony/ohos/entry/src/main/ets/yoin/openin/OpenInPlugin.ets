import {
  Any,
  FlutterPlugin,
  FlutterPluginBinding,
  MethodCall,
  MethodCallHandler,
  MethodChannel,
  MethodResult
} from '@ohos/flutter_ohos';
import { common, Want } from '@kit.AbilityKit';
import { BusinessError, pasteboard } from '@kit.BasicServicesKit';
import { systemShare } from '@kit.ShareKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { InboxAudioIntake } from '../inbox/InboxAudioIntake';
import { InboxImageIntake } from '../inbox/InboxImageIntake';

/** Most pictures taken in from one share (Android InboxImages.MAX_PER_SHARE: the free Inbox holds ten things). */
const MAX_IMAGES_PER_SHARE = 10;

const CHANNEL = 'yoin/open_in';
const DOMAIN = 0x590a;
const TAG = 'YoinOpenIn';

/** The share sheet's action (module.json5 skills). */
const SEND_DATA = 'ohos.want.action.sendData';

/** The Want parameter naming the app that shared (Want.d.ts). */
const CALLER_BUNDLE = 'ohos.aafwk.param.callerBundleName';

/** AppStorage keys the Index page's PasteButton follows (pages/Index.ets). */
export const PASTE_ACTIVE = 'yoinPasteActive';
export const PASTE_X = 'yoinPasteX';
export const PASTE_Y = 'yoinPasteY';
export const PASTE_HEIGHT = 'yoinPasteHeight';
export const PASTE_BACKGROUND = 'yoinPasteBackground';
export const PASTE_FOREGROUND = 'yoinPasteForeground';

/** The Inbox drop area's 粘贴 (YOI-97): a second PasteButton the Index page draws, over the drop area's slot. */
export const INBOX_PASTE_ACTIVE = 'yoinInboxPasteActive';
export const INBOX_PASTE_X = 'yoinInboxPasteX';
export const INBOX_PASTE_Y = 'yoinInboxPasteY';
export const INBOX_PASTE_HEIGHT = 'yoinInboxPasteHeight';
export const INBOX_PASTE_BACKGROUND = 'yoinInboxPasteBackground';
export const INBOX_PASTE_FOREGROUND = 'yoinInboxPasteForeground';
export const INBOX_PASTE_FONT_SIZE = 'yoinInboxPasteFontSize';
export const INBOX_PASTE_FONT_WEIGHT = 'yoinInboxPasteFontWeight';
export const INBOX_PASTE_ICON_SIZE = 'yoinInboxPasteIconSize';
export const INBOX_PASTE_GAP = 'yoinInboxPasteGap';
export const INBOX_PASTE_PADDING = 'yoinInboxPastePadding';

/**
 * Open in Yoin on HarmonyOS (docs/open-in-yoin.md, harmony/docs/open-in-yoin.md):
 *
 * - Share target: text or a link shared to Yoin from the system share sheet (module.json5: EntryAbility's
 *   `ohos.want.action.sendData` skill for `general.text` / `general.hyperlink`) arrives in onCreate / onNewWant;
 *   [deliverFrom] reads it with Share Kit's `systemShare.getSharedData` and hands the text to Dart (a cold start's
 *   waits for `ready`).
 * - Clipboard: Yoin never reads the pasteboard on its own (that needs the restricted READ_PASTEBOARD). `probe` asks
 *   only what needs no permission: the pasteboard's change count and whether it holds a URL (`detectPatterns`). The
 *   Paste card then shows the system's PasteButton security control, drawn by the Index page over Flutter at the
 *   rect Dart gives (`showPaste`); the user's tap on it grants this one read, and the text goes to Dart (`pasted`).
 */
export class OpenInHost {
  private static channel: MethodChannel | null = null;
  private static ready = false;
  private static pending: string | null = null;
  private static pendingFiles: Map<string, Any> | null = null;
  private static context: common.Context | null = null;

  /** The ability's context: where shared audio files are copied to (its filesDir). */
  static bindContext(context: common.Context): void {
    OpenInHost.context = context;
  }

  static attach(channel: MethodChannel): void {
    OpenInHost.channel = channel;
    OpenInHost.ready = false;
  }

  static detach(): void {
    OpenInHost.channel = null;
    OpenInHost.ready = false;
    OpenInHost.hidePaste();
    OpenInHost.hideInboxPaste();
  }

  static markReady(): void {
    OpenInHost.ready = true;
    const pending = OpenInHost.pending;
    OpenInHost.pending = null;
    if (pending !== null) {
      OpenInHost.send('shared', pending);
    }
    const files: Map<string, Any> | null = OpenInHost.pendingFiles;
    OpenInHost.pendingFiles = null;
    if (files !== null) {
      OpenInHost.channel?.invokeMethod('sharedFiles', files);
    }
  }

  /** A share from the system share sheet: its text (or link) to Dart, once. */
  static deliverFrom(want: Want): void {
    if (want.action !== SEND_DATA) {
      return;
    }
    const caller: Any = want.parameters?.[CALLER_BUNDLE];
    systemShare.getSharedData(want).then(async (data: systemShare.SharedData) => {
      let text: string | null = null;
      // Audio files (Inbox phase 2) and pictures (YOI-97): copied in at once, while the share's read grant holds.
      const context = OpenInHost.context;
      const files: Array<Map<string, Any>> = [];
      let images = 0;
      for (const record of data.getRecords()) {
        if (context !== null && InboxAudioIntake.isAudioRecord(record.utd, record.uri)) {
          files.push(await InboxAudioIntake.intake(context, record.uri as string, record.utd));
        } else if (context !== null && InboxImageIntake.isImageRecord(record.utd, record.uri)) {
          if (images++ >= MAX_IMAGES_PER_SHARE) {
            continue;
          }
          const kept: Map<string, Any> = await InboxImageIntake.intake(context, record.uri as string);
          kept.set('kind', 'image');
          files.push(kept);
        }
      }
      if (files.length > 0) {
        const payload: Map<string, Any> = new Map();
        payload.set('files', files);
        payload.set('app', typeof caller === 'string' ? caller as string : '');
        if (OpenInHost.channel !== null && OpenInHost.ready) {
          OpenInHost.channel.invokeMethod('sharedFiles', payload);
        } else {
          OpenInHost.pendingFiles = payload;
        }
        return;
      }
      for (const record of data.getRecords()) {
        const content = record.content ?? (record.utd === 'general.hyperlink' ? record.uri : undefined);
        if (content !== undefined && content.trim().length > 0) {
          text = content;
          break;
        }
      }
      if (text === null) {
        hilog.info(DOMAIN, TAG, 'shared without text');
        return;
      }
      if (OpenInHost.channel !== null && OpenInHost.ready) {
        OpenInHost.send('shared', text);
      } else {
        OpenInHost.pending = text;
      }
    }).catch((e: BusinessError) => {
      hilog.warn(DOMAIN, TAG, 'getSharedData failed: %{public}d', e.code);
    });
  }

  /** What the pasteboard says without being read: its change count and whether it holds a URL. */
  static async probe(): Promise<Map<string, Any>> {
    const result: Map<string, Any> = new Map();
    const board = pasteboard.getSystemPasteboard();
    try {
      result.set('changeCount', board.getChangeCount());
    } catch (e) {
      result.set('changeCount', -1);
    }
    let url = false;
    try {
      if (board.hasDataSync()) {
        const found: Array<pasteboard.Pattern> = await board.detectPatterns([pasteboard.Pattern.URL]);
        url = found.indexOf(pasteboard.Pattern.URL) >= 0;
      }
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'detectPatterns failed: %{public}d', (e as BusinessError).code);
    }
    result.set('url', url);
    return result;
  }

  /** The PasteButton over Flutter at ([x], [y]) vp, [height] tall, in the card's colours (ARGB). */
  static showPaste(x: number, y: number, height: number, background: number, foreground: number): void {
    AppStorage.setOrCreate(PASTE_X, x);
    AppStorage.setOrCreate(PASTE_Y, y);
    AppStorage.setOrCreate(PASTE_HEIGHT, height);
    AppStorage.setOrCreate(PASTE_BACKGROUND, background);
    AppStorage.setOrCreate(PASTE_FOREGROUND, foreground);
    AppStorage.setOrCreate(PASTE_ACTIVE, true);
  }

  static hidePaste(): void {
    AppStorage.setOrCreate(PASTE_ACTIVE, false);
  }

  /** The PasteButton was tapped: on SUCCESS this one read is allowed; the text (or nothing) goes to Dart. */
  static onPasteClick(result: PasteButtonOnClickResult): void {
    if (result !== PasteButtonOnClickResult.SUCCESS) {
      hilog.warn(DOMAIN, TAG, 'paste not granted');
      OpenInHost.send('pasted', '');
      return;
    }
    pasteboard.getSystemPasteboard().getData().then((data: pasteboard.PasteData) => {
      let text = '';
      try {
        text = data.getPrimaryText() ?? '';
        if (text.length === 0 && data.getRecordCount() > 0) {
          text = data.getRecord(0).toPlainText();
        }
      } catch (e) {
        text = '';
      }
      OpenInHost.send('pasted', text);
    }).catch((e: BusinessError) => {
      hilog.warn(DOMAIN, TAG, 'paste read failed: %{public}d', e.code);
      OpenInHost.send('pasted', '');
    });
  }

  /** The measures of Dart's pill, where it sent them: the button must not change size as it comes up over the pill. */
  static setInboxPasteLook(call: MethodCall): void {
    const fontSize: Any = call.argument('fontSize');
    if (typeof fontSize === 'number') {
      AppStorage.setOrCreate(INBOX_PASTE_FONT_SIZE, fontSize as number);
    }
    const fontWeight: Any = call.argument('fontWeight');
    if (typeof fontWeight === 'number') {
      AppStorage.setOrCreate(INBOX_PASTE_FONT_WEIGHT, fontWeight as number);
    }
    const iconSize: Any = call.argument('iconSize');
    if (typeof iconSize === 'number') {
      AppStorage.setOrCreate(INBOX_PASTE_ICON_SIZE, iconSize as number);
    }
    const gap: Any = call.argument('gap');
    if (typeof gap === 'number') {
      AppStorage.setOrCreate(INBOX_PASTE_GAP, gap as number);
    }
    const padding: Any = call.argument('padding');
    if (typeof padding === 'number') {
      AppStorage.setOrCreate(INBOX_PASTE_PADDING, padding as number);
    }
  }

  /** The Inbox drop area's PasteButton over Flutter at ([x], [y]) vp, [height] tall, in the pill's colours (ARGB). */
  static showInboxPaste(x: number, y: number, height: number, background: number, foreground: number): void {
    AppStorage.setOrCreate(INBOX_PASTE_X, x);
    AppStorage.setOrCreate(INBOX_PASTE_Y, y);
    AppStorage.setOrCreate(INBOX_PASTE_HEIGHT, height);
    AppStorage.setOrCreate(INBOX_PASTE_BACKGROUND, background);
    AppStorage.setOrCreate(INBOX_PASTE_FOREGROUND, foreground);
    AppStorage.setOrCreate(INBOX_PASTE_ACTIVE, true);
  }

  static hideInboxPaste(): void {
    AppStorage.setOrCreate(INBOX_PASTE_ACTIVE, false);
  }

  /**
   * The drop area's PasteButton was tapped (YOI-97): on SUCCESS this one read is allowed. Pictures on the pasteboard
   * (a PixelMap, or a file URI that is a picture; ten at most) are copied in as the share's are and go to Dart as
   * `inboxPasted` {images: [intake maps]}; else its text as {text}; not granted as {denied: true}.
   */
  static onInboxPasteClick(result: PasteButtonOnClickResult): void {
    const answer: Map<string, Any> = new Map();
    if (result !== PasteButtonOnClickResult.SUCCESS) {
      hilog.warn(DOMAIN, TAG, 'inbox paste not granted');
      answer.set('denied', true);
      OpenInHost.channel?.invokeMethod('inboxPasted', answer);
      return;
    }
    pasteboard.getSystemPasteboard().getData().then(async (data: pasteboard.PasteData) => {
      const context = OpenInHost.context;
      const images: Array<Map<string, Any>> = [];
      let text = '';
      const count = data.getRecordCount();
      for (let i = 0; i < count && images.length < MAX_IMAGES_PER_SHARE; i++) {
        const record: pasteboard.PasteDataRecord = data.getRecord(i);
        try {
          if (context !== null && record.mimeType === pasteboard.MIMETYPE_PIXELMAP && record.pixelMap !== undefined) {
            const kept: Map<string, Any> = await InboxImageIntake.intakePixelMap(context, record.pixelMap);
            kept.set('kind', 'image');
            images.push(kept);
          } else if (context !== null && record.uri !== undefined && record.uri.length > 0 &&
            InboxImageIntake.isImageRecord(record.mimeType ?? '', record.uri)) {
            const kept: Map<string, Any> = await InboxImageIntake.intake(context, record.uri);
            kept.set('kind', 'image');
            images.push(kept);
          } else if (text.length === 0) {
            text = record.plainText ?? '';
            if (text.length === 0) {
              text = record.toPlainText();
            }
          }
        } catch (e) {
          hilog.warn(DOMAIN, TAG, 'inbox paste record unread: %{public}s', JSON.stringify(e));
        }
      }
      if (images.length > 0) {
        answer.set('images', images);
      } else {
        answer.set('text', text);
      }
      OpenInHost.channel?.invokeMethod('inboxPasted', answer);
    }).catch((e: BusinessError) => {
      hilog.warn(DOMAIN, TAG, 'inbox paste read failed: %{public}d', e.code);
      answer.set('text', '');
      OpenInHost.channel?.invokeMethod('inboxPasted', answer);
    });
  }

  private static send(method: string, text: string): void {
    OpenInHost.channel?.invokeMethod(method, text);
  }
}

/**
 * Serves `yoin/open_in` for Dart's `ChannelOpenInHost` (lib/platform/openin/open_in_host.dart): `ready`, `probe`,
 * `showPaste` {x, y, height, background, foreground}, `hidePaste`, `showInboxPaste` / `hideInboxPaste` (the Inbox
 * drop area's own PasteButton); it calls Dart's `shared` (text shared to Yoin), `pasted` (the PasteButton's text,
 * empty when there was none) and `inboxPasted` (the drop area's: {images} or {text} or {denied}).
 */
export default class YoinOpenInPlugin implements FlutterPlugin, MethodCallHandler {
  private channel: MethodChannel | null = null;

  getUniqueClassName(): string {
    return 'YoinOpenInPlugin';
  }

  onAttachedToEngine(binding: FlutterPluginBinding): void {
    this.channel = new MethodChannel(binding.getBinaryMessenger(), CHANNEL);
    this.channel.setMethodCallHandler(this);
    OpenInHost.attach(this.channel);
  }

  onDetachedFromEngine(binding: FlutterPluginBinding): void {
    this.channel?.setMethodCallHandler(null);
    this.channel = null;
    OpenInHost.detach();
  }

  onMethodCall(call: MethodCall, result: MethodResult): void {
    switch (call.method) {
      case 'ready':
        OpenInHost.markReady();
        result.success(null);
        return;
      case 'probe':
        OpenInHost.probe().then((answer: Map<string, Any>) => result.success(answer));
        return;
      case 'showPaste': {
        const x: Any = call.argument('x');
        const y: Any = call.argument('y');
        const height: Any = call.argument('height');
        const background: Any = call.argument('background');
        const foreground: Any = call.argument('foreground');
        if (typeof x !== 'number' || typeof y !== 'number' || typeof height !== 'number') {
          result.error('bad_args', 'showPaste needs x, y and height', null);
          return;
        }
        OpenInHost.showPaste(x as number, y as number, height as number,
          typeof background === 'number' ? background as number : 0xFF000000,
          typeof foreground === 'number' ? foreground as number : 0xFFFFFFFF);
        result.success(null);
        return;
      }
      case 'hidePaste':
        OpenInHost.hidePaste();
        result.success(null);
        return;
      case 'showInboxPaste': {
        const x: Any = call.argument('x');
        const y: Any = call.argument('y');
        const height: Any = call.argument('height');
        const background: Any = call.argument('background');
        const foreground: Any = call.argument('foreground');
        if (typeof x !== 'number' || typeof y !== 'number' || typeof height !== 'number') {
          result.error('bad_args', 'showInboxPaste needs x, y and height', null);
          return;
        }
        OpenInHost.setInboxPasteLook(call);
        OpenInHost.showInboxPaste(x as number, y as number, height as number,
          typeof background === 'number' ? background as number : 0xFF000000,
          typeof foreground === 'number' ? foreground as number : 0xFFFFFFFF);
        result.success(null);
        return;
      }
      case 'hideInboxPaste':
        OpenInHost.hideInboxPaste();
        result.success(null);
        return;
      default:
        result.notImplemented();
    }
  }
}
