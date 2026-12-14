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
}
