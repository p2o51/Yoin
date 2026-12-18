import { common } from '@kit.AbilityKit';
import { fileIo as fs } from '@kit.CoreFileKit';
import { cryptoFramework } from '@kit.CryptoArchitectureKit';
import { image } from '@kit.ImageKit';
import { util } from '@kit.ArkTS';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { Any } from '@ohos/flutter_ohos';

const DOMAIN = 0x590a;
const TAG = 'YoinInbox';

/** The largest picture taken in (Android InboxImages.MAX_INPUT_BYTES). */
const MAX_INPUT_BYTES = 40 * 1024 * 1024;

/** Kept no wider than this: a phone screenshot's width, text still sharp (MAX_WIDTH). */
const MAX_WIDTH = 1600;

/** Kept no larger than this many pixels: a long scrolling screenshot at 1440 wide fits (MAX_PIXELS). */
const MAX_PIXELS = 16 * 1024 * 1024;

/** A copy kept as it came is no larger than this (MAX_KEPT_BYTES). */
const MAX_KEPT_BYTES = 12 * 1024 * 1024;

const JPEG_QUALITY = 90;

/** The extensions a picture shared in can carry (when its UTD doesn't say). */
const IMAGE_EXTENSIONS: string[] = ['jpg', 'jpeg', 'png', 'webp', 'heic', 'heif', 'gif', 'bmp'];

/** How an EXIF orientation turns the picture upright: degrees clockwise, then a mirror. */
class Turn {
  readonly degrees: number;
  readonly mirror: boolean;

  constructor(degrees: number, mirror: boolean) {
    this.degrees = degrees;
    this.mirror = mirror;
  }

  get upright(): boolean {
    return this.degrees === 0 && !this.mirror;
  }
}

/**
 * Screenshots and photos shared to Yoin or picked in the Inbox (YOI-97; Dart's lib/data/inbox/image/inbox_images.dart,
 * Android InboxImages.normalize): each one copied into the app's own Inbox image folder
 * (`<filesDir>/inbox/images/<uuid>.<ext>`, private, never backed up) while hashing its bytes (SHA-256: the same
 * picture twice is one entry), then kept as it came when it is a JPEG, PNG or WebP of a sensible size the right way
 * up; else decoded, turned upright by its EXIF orientation, scaled to fit [MAX_WIDTH] and [MAX_PIXELS] and written as
 * a JPEG. Dart gets one map per picture: {status: kept | not_image | too_large | failed, name, path, hash, mime,
 * width, height, size}; it keeps the entry or deletes the copy.
 *
 * [readText] reads a kept copy's text on the device with Core Vision Kit's text recognition (Chinese, English,
 * Japanese, Korean in one pass); nothing leaves the device.
 */
export class InboxImageIntake {
  /** Whether a shared record is a file that may be a picture (by its UTD, else its name). */
  static isImageRecord(utd: string, uri: string | undefined): boolean {
    if (uri === undefined || uri.length === 0) {
      return false;
    }
    if (utd.indexOf('image') >= 0 || utd === 'general.jpeg' || utd === 'general.png' || utd === 'general.webp' ||
      utd === 'general.heif' || utd === 'general.heic' || utd === 'general.gif' || utd === 'com.microsoft.bmp') {
      return true;
    }
    return IMAGE_EXTENSIONS.indexOf(InboxImageIntake.extensionOf(InboxImageIntake.nameOf(uri))) >= 0;
  }

  static nameOf(uri: string): string {
    const path = uri.split('?')[0];
    const last = path.substring(path.lastIndexOf('/') + 1);
    try {
      return decodeURIComponent(last);
    } catch (e) {
      return last;
    }
  }

  static extensionOf(name: string): string {
    const dot = name.lastIndexOf('.');
    return dot < 0 ? '' : name.substring(dot + 1).toLowerCase();
  }

  static folder(context: common.Context): string {
    return `${context.filesDir}/inbox/images`;
  }

  /** Copies [uri] in and makes it the copy kept; never throws. */
  static async intake(context: common.Context, uri: string): Promise<Map<string, Any>> {
    const result: Map<string, Any> = new Map();
    result.set('name', InboxImageIntake.nameOf(uri));
    const dir = InboxImageIntake.folder(context);
    const stem = util.generateRandomUUID(false);
    const part = `${dir}/${stem}.part`;
    let hash: string | null = null;
    let tooLarge = false;
    let source: fs.File | null = null;
    try {
      fs.mkdirSync(dir, true);
      source = fs.openSync(uri, fs.OpenMode.READ_ONLY);
      const size = fs.statSync(source.fd).size;
      if (size > MAX_INPUT_BYTES) {
        tooLarge = true;
      } else {
        hash = InboxImageIntake.copyHashing(source.fd, part);
        tooLarge = hash === null && InboxImageIntake.sizeOf(part) > MAX_INPUT_BYTES;
      }
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'picture not copied: %{public}s', JSON.stringify(e));
    } finally {
      InboxImageIntake.close(source);
    }
    if (hash === null) {
      InboxImageIntake.remove(part);
      result.set('status', tooLarge ? 'too_large' : 'failed');
      return result;
    }
    try {
      const kept = await InboxImageIntake.normalize(part, `${dir}/${stem}`, result);
      result.set('status', kept ? 'kept' : 'not_image');
      if (kept) {
        result.set('hash', hash);
      }
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'picture not kept: %{public}s', JSON.stringify(e));
      result.set('status', 'not_image');
    }
    InboxImageIntake.remove(part);
    return result;
  }

  /** A picture pasted as pixels (YOI-97's 粘贴): written out as a PNG in the cache, then taken in as a file is. */
  static async intakePixelMap(context: common.Context, pixels: image.PixelMap): Promise<Map<string, Any>> {
    const temp = `${context.cacheDir}/inbox-paste-${util.generateRandomUUID(false)}.png`;
    try {
      const packer = image.createImagePacker();
      const bytes: ArrayBuffer = await packer.packToData(pixels, { format: 'image/png', quality: 100 });
      await packer.release();
      const out = fs.openSync(temp, fs.OpenMode.CREATE | fs.OpenMode.WRITE_ONLY | fs.OpenMode.TRUNC);
      try {
        fs.writeSync(out.fd, bytes);
      } finally {
        fs.closeSync(out);
      }
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'pasted picture not written: %{public}s', JSON.stringify(e));
      InboxImageIntake.remove(temp);
      const failed: Map<string, Any> = new Map();
      failed.set('status', 'failed');
      failed.set('name', '');
      return failed;
    }
    const kept: Map<string, Any> = await InboxImageIntake.intake(context, temp);
    kept.set('name', '');
    InboxImageIntake.remove(temp);
    return kept;
  }

  /** Writes [fd]'s bytes to [path] while hashing them; null when empty or larger than [MAX_INPUT_BYTES]. */
  private static copyHashing(fd: number, path: string): string | null {
    const md = cryptoFramework.createMd('SHA256');
    const out = fs.openSync(path, fs.OpenMode.CREATE | fs.OpenMode.WRITE_ONLY | fs.OpenMode.TRUNC);
    let total = 0;
    try {
      const buffer = new ArrayBuffer(64 * 1024);
      while (true) {
        const n = fs.readSync(fd, buffer);
        if (n <= 0) {
          break;
        }
        total += n;
        if (total > MAX_INPUT_BYTES) {
          return null;
        }
        md.updateSync({ data: new Uint8Array(buffer, 0, n) });
        fs.writeSync(out.fd, buffer, { length: n });
      }
    } finally {
      InboxImageIntake.close(out);
    }
    if (total === 0) {
      return null;
    }
    const digest = md.digestSync().data;
    let hex = '';
    for (let i = 0; i < digest.length; i++) {
      hex += (digest[i] + 0x100).toString(16).substring(1);
    }
    return hex;
  }

  /**
   * The copy at [source] as it will be kept, at [target] plus its extension: as it came when plain and upright,
   * else decoded, turned, scaled and written as a JPEG. False when it isn't a picture the device can open.
   */
  private static async normalize(source: string, target: string, out: Map<string, Any>): Promise<boolean> {
    const imageSource = image.createImageSource(source);
    try {
      const info = await imageSource.getImageInfo(0);
      const w = info.size.width;
      const h = info.size.height;
      if (w <= 0 || h <= 0) {
        return false;
      }
      const mime = (info.mimeType ?? '').toLowerCase();
      const turn = await InboxImageIntake.turnOf(imageSource);
      const plainExtension = InboxImageIntake.keptAsIs(mime);
      const fits = w <= MAX_WIDTH && w * h <= MAX_PIXELS && InboxImageIntake.sizeOf(source) <= MAX_KEPT_BYTES;
      if (plainExtension !== null && fits && turn.upright) {
        const path = `${target}.${plainExtension}`;
        fs.renameSync(source, path);
        InboxImageIntake.describe(out, path, mime, w, h);
        return true;
      }
      const scale = Math.min(1.0, MAX_WIDTH / w, Math.sqrt(MAX_PIXELS / (w * h)));
      const tw = Math.max(1, Math.round(w * scale));
      const th = Math.max(1, Math.round(h * scale));
      const options: image.DecodingOptions = {
        desiredSize: { width: tw, height: th },
        editable: true,
        desiredPixelFormat: image.PixelMapFormat.RGBA_8888,
      };
      const pixels = await imageSource.createPixelMap(options);
      try {
        const decoded = await pixels.getImageInfo();
        // A decoder that already applied the orientation hands back the sides swapped: no second turn then.
        const alreadyTurned = (turn.degrees === 90 || turn.degrees === 270) && decoded.size.width === th &&
          decoded.size.height === tw && tw !== th;
        if (!alreadyTurned && turn.degrees !== 0) {
          await pixels.rotate(turn.degrees);
        }
        if (!alreadyTurned && turn.mirror) {
          await pixels.flip(true, false);
        }
        const packer = image.createImagePacker();
        const bytes: ArrayBuffer = await packer.packToData(pixels, { format: 'image/jpeg', quality: JPEG_QUALITY });
        await packer.release();
        const path = `${target}.jpg`;
        const file = fs.openSync(path, fs.OpenMode.CREATE | fs.OpenMode.WRITE_ONLY | fs.OpenMode.TRUNC);
        try {
          fs.writeSync(file.fd, bytes);
        } finally {
          InboxImageIntake.close(file);
        }
        const kept = await pixels.getImageInfo();
        InboxImageIntake.describe(out, path, 'image/jpeg', kept.size.width, kept.size.height);
        return true;
      } finally {
        await pixels.release();
      }
    } catch (e) {
      hilog.info(DOMAIN, TAG, 'not a picture: %{public}s', JSON.stringify(e));
      return false;
    } finally {
      await imageSource.release();
    }
  }

  private static describe(out: Map<string, Any>, path: string, mime: string, width: number, height: number): void {
    out.set('path', path);
    out.set('mime', mime);
    out.set('width', width);
    out.set('height', height);
    out.set('size', InboxImageIntake.sizeOf(path));
  }

  private static keptAsIs(mime: string): string | null {
    switch (mime) {
      case 'image/jpeg':
        return 'jpg';
      case 'image/png':
        return 'png';
      case 'image/webp':
        return 'webp';
      default:
        return null;
    }
  }

  /** The picture's EXIF orientation as a turn (upright when it has none, or it can't be read). */
  private static async turnOf(source: image.ImageSource): Promise<Turn> {
    let value = '';
    try {
      value = (await source.getImageProperty(image.PropertyKey.ORIENTATION)).toLowerCase().trim();
    } catch (e) {
      return new Turn(0, false);
    }
    // The property reads as its number or its name ("Right-top"), by system version.
    switch (value) {
      case '2':
      case 'top-right':
        return new Turn(0, true);
      case '3':
      case 'bottom-right':
        return new Turn(180, false);
      case '4':
      case 'bottom-left':
        return new Turn(180, true);
      case '5':
      case 'left-top':
        return new Turn(90, true);
      case '6':
      case 'right-top':
        return new Turn(90, false);
      case '7':
      case 'right-bottom':
        return new Turn(270, true);
      case '8':
      case 'left-bottom':
        return new Turn(270, false);
      default:
        return new Turn(0, false);
    }
  }

  // ── reading the text ────────────────────────────────────────────────────────────────────────────────────────────

  /** The longest strip read at once, as a multiple of its width (very tall screenshots are read in strips). */
  static readonly STRIP_RATIO = 2.5;

  /** How much one strip overlaps the next, as a share of the width (a line cut by one edge is whole in the other). */
  static readonly STRIP_OVERLAP = 0.25;

  static sizeOf(path: string): number {
    try {
      return fs.statSync(path).size;
    } catch (e) {
      return 0;
    }
  }

  static remove(path: string): void {
    try {
      if (fs.accessSync(path)) {
        fs.unlinkSync(path);
      }
    } catch (e) {
      // Gone already.
    }
  }

  private static close(file: fs.File | null): void {
    if (file === null) {
      return;
    }
    try {
      fs.closeSync(file);
    } catch (e) {
      // Closed.
    }
  }
}
