import { common } from '@kit.AbilityKit';
import { fileIo as fs } from '@kit.CoreFileKit';
import { image } from '@kit.ImageKit';
import { media } from '@kit.MediaKit';
import { util } from '@kit.ArkTS';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { Any } from '@ohos/flutter_ohos';

const DOMAIN = 0x590a;
const TAG = 'YoinInbox';

/** The largest file kept (Dart's InboxAudioFiles.maxBytes; a long lossless live set fits). */
const MAX_BYTES = 600 * 1024 * 1024;

/** The extensions an audio file shared in can carry (Dart decides for good with its name and type). */
const AUDIO_EXTENSIONS: string[] = ['mp3', 'm4a', 'flac', 'ogg', 'opus', 'wav', 'aac'];

/**
 * Audio files shared to Yoin (Inbox phase 2; Dart's lib/data/inbox/inbox_audio_files.dart): each one copied into the
 * app's own Inbox folder (`<filesDir>/inbox/audio/<uuid>.<ext>`, private, never backed up) before the share's read
 * grant lapses, its tags read with AVMetadataExtractor (title, artist, album, length) and its embedded cover written
 * beside it as JPEG. Dart gets one map per file: {name, mime, path, size, title, artist, album, durationMs, coverPath,
 * tooLarge}; it keeps or refuses the copy (and deletes a refused one).
 */
export class InboxAudioIntake {
  /** Whether a shared record is a file that may be audio (by its UTD, else its name). */
  static isAudioRecord(utd: string, uri: string | undefined): boolean {
    if (uri === undefined || uri.length === 0) {
      return false;
    }
    if (utd.indexOf('audio') >= 0 || utd === 'general.mp3' || utd === 'general.flac' || utd === 'general.ogg') {
      return true;
    }
    return AUDIO_EXTENSIONS.indexOf(InboxAudioIntake.extensionOf(InboxAudioIntake.nameOf(uri))) >= 0;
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

  /** Copies [uri] in and reads its tags; never throws (a file it can't read comes back without a path). */
  static async intake(context: common.Context, uri: string, utd: string): Promise<Map<string, Any>> {
    const result: Map<string, Any> = new Map();
    const name = InboxAudioIntake.nameOf(uri);
    result.set('name', name);
    result.set('mime', utd);
    let source: fs.File | null = null;
    try {
      source = fs.openSync(uri, fs.OpenMode.READ_ONLY);
      const size = fs.statSync(source.fd).size;
      result.set('size', size);
      if (size > MAX_BYTES) {
        result.set('tooLarge', true);
        return result;
      }
      const dir = `${context.filesDir}/inbox/audio`;
      fs.mkdirSync(dir, true);
      const stem = util.generateRandomUUID(false);
      const ext = InboxAudioIntake.extensionOf(name);
      const dest = `${dir}/${stem}.${ext.length > 0 ? ext : 'audio'}`;
      fs.copyFileSync(source.fd, dest);
      result.set('path', dest);
      await InboxAudioIntake.readTags(dest, `${dir}/${stem}.cover.jpg`, result);
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'shared file not copied: %{public}s', JSON.stringify(e));
    } finally {
      if (source !== null) {
        try {
          fs.closeSync(source);
        } catch (e) {
          // Already closed.
        }
      }
    }
    return result;
  }

  private static async readTags(path: string, coverPath: string, out: Map<string, Any>): Promise<void> {
    let file: fs.File | null = null;
    let extractor: media.AVMetadataExtractor | null = null;
    try {
      file = fs.openSync(path, fs.OpenMode.READ_ONLY);
      extractor = await media.createAVMetadataExtractor();
      extractor.fdSrc = { fd: file.fd };
      const meta: media.AVMetadata = await extractor.fetchMetadata();
      InboxAudioIntake.put(out, 'title', meta.title);
      InboxAudioIntake.put(out, 'artist', meta.artist ?? meta.albumArtist);
      InboxAudioIntake.put(out, 'album', meta.album);
      const ms = Number(meta.duration ?? '');
      if (!isNaN(ms) && ms > 0) {
        out.set('durationMs', ms);
      }
      try {
        const cover: image.PixelMap = await extractor.fetchAlbumCover();
        const packer = image.createImagePacker();
        const bytes: ArrayBuffer = await packer.packToData(cover, { format: 'image/jpeg', quality: 90 });
        await packer.release();
        await cover.release();
        const target = fs.openSync(coverPath, fs.OpenMode.CREATE | fs.OpenMode.WRITE_ONLY | fs.OpenMode.TRUNC);
        fs.writeSync(target.fd, bytes);
        fs.closeSync(target);
        out.set('coverPath', coverPath);
      } catch (e) {
        // No embedded cover.
      }
    } catch (e) {
      hilog.info(DOMAIN, TAG, 'tags unreadable: %{public}s', JSON.stringify(e));
    } finally {
      if (extractor !== null) {
        try {
          await extractor.release();
        } catch (e) {
          // Released.
        }
      }
      if (file !== null) {
        try {
          fs.closeSync(file);
        } catch (e) {
          // Closed.
        }
      }
    }
  }

  private static put(out: Map<string, Any>, key: string, value: string | undefined): void {
    if (value !== undefined && value.trim().length > 0) {
      out.set(key, value.trim());
    }
  }
}
