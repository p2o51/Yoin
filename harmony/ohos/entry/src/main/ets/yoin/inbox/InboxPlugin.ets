import {
  FlutterPlugin,
  FlutterPluginBinding,
  MethodCall,
  MethodCallHandler,
  MethodChannel,
  MethodResult
} from '@ohos/flutter_ohos';
import { common } from '@kit.AbilityKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { scanBarcode, scanCore } from '@kit.ScanKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { image } from '@kit.ImageKit';
import { photoAccessHelper } from '@kit.MediaLibraryKit';
import { textRecognition } from '@kit.CoreVisionKit';
import { textProcessing } from '@kit.NaturalLanguageKit';
import { Any } from '@ohos/flutter_ohos';
import { InboxImageIntake } from './InboxImageIntake';

const CHANNEL = 'yoin/inbox';
const DOMAIN = 0x590a;
const TAG = 'YoinInbox';

/**
 * Serves `yoin/inbox` for Dart's `ChannelInboxHost` (lib/platform/inbox/inbox_host.dart):
 *
 * - `scanBarcode`: the Inbox "+" sheet's album barcode, read with Scan Kit's default scanning UI
 *   (`scanBarcode.startScanForResult`: the system's own camera page, no camera permission of Yoin's), EAN-8 / EAN-13 /
 *   UPC-A / UPC-E only. Answers the code's digits, null when the user backed out, and the error `unsupported` where
 *   the device has no Scan Kit (the sheet then takes typed digits).
 * - `pickImages` {max}: the system photo picker (PhotoViewPicker: no media permission of Yoin's), each picture
 *   picked copied in by [InboxImageIntake] (YOI-97). Answers the intake maps; an empty list when the user backed out.
 * - `readText` {path}: the kept copy's text read on the device with Core Vision Kit (`textRecognition`): one map per
 *   line {text, left, top, right, bottom} in the copy's pixels. A very tall screenshot is read in overlapping strips.
 *   The error `unsupported` where the device has no text recognition, `failed` when it couldn't read.
 * - `segmentWords` {lines}: each line split into words with Natural Language Kit (`textProcessing.getWordSegment`):
 *   the word picker's tiles. A map line → words; lines it couldn't split are left out (Dart splits those itself).
 */
export default class YoinInboxPlugin implements FlutterPlugin, MethodCallHandler {
  private channel: MethodChannel | null = null;
  private readonly context: common.UIAbilityContext;

  constructor(context: common.UIAbilityContext) {
    this.context = context;
  }

  getUniqueClassName(): string {
    return 'YoinInboxPlugin';
  }

  onAttachedToEngine(binding: FlutterPluginBinding): void {
    this.channel = new MethodChannel(binding.getBinaryMessenger(), CHANNEL);
    this.channel.setMethodCallHandler(this);
  }

  onDetachedFromEngine(binding: FlutterPluginBinding): void {
    this.channel?.setMethodCallHandler(null);
    this.channel = null;
  }

  onMethodCall(call: MethodCall, result: MethodResult): void {
    switch (call.method) {
      case 'scanBarcode':
        this.scan(result);
        return;
      case 'pickImages': {
        const max: Any = call.argument('max');
        this.pickImages(typeof max === 'number' ? max as number : 10, result);
        return;
      }
      case 'readText': {
        const path: Any = call.argument('path');
        if (typeof path !== 'string' || !(path as string).startsWith(InboxImageIntake.folder(this.context))) {
          result.error('bad_args', 'readText needs a kept picture', null);
          return;
        }
        this.readText(path as string, result);
        return;
      }
      case 'segmentWords': {
        const lines: Any = call.argument('lines');
        this.segmentWords(Array.isArray(lines) ? lines as Array<string> : [], result);
        return;
      }
      default:
        result.notImplemented();
    }
  }

  private scan(result: MethodResult): void {
    if (!canIUse('SystemCapability.Multimedia.Scan.ScanBarcode')) {
      result.error('unsupported', 'Scan Kit is not on this device', null);
      return;
    }
    const options: scanBarcode.ScanOptions = {
      scanTypes: [scanCore.ScanType.EAN13_CODE, scanCore.ScanType.EAN8_CODE, scanCore.ScanType.UPC_A_CODE,
        scanCore.ScanType.UPC_E_CODE],
      enableMultiMode: false,
      enableAlbum: true
    };
    try {
      scanBarcode.startScanForResult(this.context, options).then((scanned: scanBarcode.ScanResult) => {
        result.success(scanned.originalValue);
      }).catch((e: BusinessError) => {
        if (e.code === scanCore.ScanErrorCode.SCAN_SERVICE_CANCELED) {
          result.success(null);
          return;
        }
        hilog.warn(DOMAIN, TAG, 'scan failed: %{public}d', e.code);
        result.error('failed', `scan failed: ${e.code}`, null);
      });
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'scan unavailable: %{public}s', JSON.stringify(e));
      result.error('unsupported', 'Scan Kit unavailable', null);
    }
  }

  private pickImages(max: number, result: MethodResult): void {
    const options = new photoAccessHelper.PhotoSelectOptions();
    options.MIMEType = photoAccessHelper.PhotoViewMIMETypes.IMAGE_TYPE;
    options.maxSelectNumber = Math.max(1, Math.min(max, 30));
    new photoAccessHelper.PhotoViewPicker().select(options).then(async (picked: photoAccessHelper.PhotoSelectResult) => {
      const kept: Array<Map<string, Any>> = [];
      for (const uri of picked.photoUris) {
        kept.push(await InboxImageIntake.intake(this.context, uri));
      }
      result.success(kept);
    }).catch((e: BusinessError) => {
      hilog.warn(DOMAIN, TAG, 'photo picker failed: %{public}d', e.code);
      result.error('failed', `photo picker failed: ${e.code}`, null);
    });
  }

  private readText(path: string, result: MethodResult): void {
    if (!canIUse('SystemCapability.AI.OCR.TextRecognition')) {
      result.error('unsupported', 'No text recognition on this device', null);
      return;
    }
    YoinInboxPlugin.recognize(path).then((lines: Array<Map<string, Any>>) => {
      result.success(lines);
    }).catch((e: BusinessError) => {
      hilog.warn(DOMAIN, TAG, 'text not read: %{public}s', JSON.stringify(e));
      result.error('failed', `text not read: ${e.code}`, null);
    });
  }

  /** The lines in the picture at [path], in its pixels; a tall one read strip by strip. */
  private static async recognize(path: string): Promise<Array<Map<string, Any>>> {
    const source = image.createImageSource(path);
    const lines: Array<Map<string, Any>> = [];
    try {
      const info = await source.getImageInfo(0);
      const w = info.size.width;
      const h = info.size.height;
      const strip = Math.max(1, Math.floor(w * InboxImageIntake.STRIP_RATIO));
      const overlap = Math.floor(w * InboxImageIntake.STRIP_OVERLAP);
      let top = 0;
      while (top < h) {
        const height = Math.min(strip, h - top);
        const last = top + height >= h;
        const options: image.DecodingOptions = {
          editable: true,
          desiredPixelFormat: image.PixelMapFormat.RGBA_8888,
        };
        if (top > 0 || !last) {
          options.desiredRegion = { size: { width: w, height: height }, x: 0, y: top };
        }
        const pixels = await source.createPixelMap(options);
        try {
          const read: textRecognition.TextRecognitionResult = await textRecognition.recognizeText({ pixelMap: pixels }, { isDirectionDetectionSupported: false });
          for (const block of read.blocks) {
            for (const line of block.lines) {
              const map: Map<string, Any> | null = YoinInboxPlugin.lineOf(line, top);
              if (map === null) {
                continue;
              }
              // Strips overlap: a line is the strip's whose own half of the overlap holds its middle.
              const middle = ((map.get('top') as number) + (map.get('bottom') as number)) / 2 - top;
              if (top > 0 && middle < overlap / 2) {
                continue;
              }
              if (!last && middle >= height - overlap / 2) {
                continue;
              }
              lines.push(map);
            }
          }
        } finally {
          await pixels.release();
        }
        if (last) {
          break;
        }
        top += height - overlap;
      }
    } finally {
      await source.release();
    }
    return lines;
  }

  private static lineOf(line: textRecognition.TextLine, offsetY: number): Map<string, Any> | null {
    const text = line.value.trim();
    if (text.length === 0 || line.cornerPoints.length === 0) {
      return null;
    }
    let left = Number.MAX_VALUE;
    let top = Number.MAX_VALUE;
    let right = -Number.MAX_VALUE;
    let bottom = -Number.MAX_VALUE;
    for (const p of line.cornerPoints) {
      left = Math.min(left, p.x);
      top = Math.min(top, p.y);
      right = Math.max(right, p.x);
      bottom = Math.max(bottom, p.y);
    }
    const map: Map<string, Any> = new Map();
    map.set('text', text);
    map.set('left', Math.round(left));
    map.set('top', Math.round(top + offsetY));
    map.set('right', Math.round(right));
    map.set('bottom', Math.round(bottom + offsetY));
    // How far the line leans: its upper edge, from the first corner to the next.
    if (line.cornerPoints.length > 1) {
      const from = line.cornerPoints[0];
      const to = line.cornerPoints[1];
      map.set('angle', Math.round(Math.atan2(to.y - from.y, to.x - from.x) * 1800 / Math.PI) / 10);
    }
    return map;
  }

  private segmentWords(lines: Array<string>, result: MethodResult): void {
    if (!canIUse('SystemCapability.AI.NaturalLanguage.TextProcessing')) {
      result.error('unsupported', 'No word segmentation on this device', null);
      return;
    }
    YoinInboxPlugin.segment(lines).then((words: Map<string, Any>) => {
      result.success(words);
    }).catch((e: BusinessError) => {
      result.error('failed', `words not split: ${e.code}`, null);
    });
  }

  private static async segment(lines: Array<string>): Promise<Map<string, Any>> {
    const out: Map<string, Any> = new Map();
    for (const line of lines) {
      if (typeof line !== 'string' || line.trim().length === 0 || out.has(line)) {
        continue;
      }
      try {
        const segments: Array<textProcessing.WordSegment> = await textProcessing.getWordSegment(line);
        const words: Array<string> = [];
        for (const s of segments) {
          words.push(s.word);
        }
        out.set(line, words);
      } catch (e) {
        hilog.info(DOMAIN, TAG, 'line not split: %{public}s', JSON.stringify(e));
      }
    }
    return out;
  }
}
