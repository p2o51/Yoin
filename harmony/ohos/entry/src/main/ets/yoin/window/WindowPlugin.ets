import {
  Any,
  FlutterPlugin,
  FlutterPluginBinding,
  MethodCall,
  MethodCallHandler,
  MethodChannel,
  MethodResult
} from '@ohos/flutter_ohos';
import { ConfigurationConstant } from '@kit.AbilityKit';
import { display, promptAction, window } from '@kit.ArkUI';
import { deviceInfo } from '@kit.BasicServicesKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { hilog } from '@kit.PerformanceAnalysisKit';

const CHANNEL = 'yoin/window';
const TAG = 'YoinWindow';
const DOMAIN = 0x5906;

/** How long a system toast stays (Android Toast.LENGTH_SHORT). */
const TOAST_MS = 2000;

/**
 * The caption strip's height (vp; the system allows 37–112). The system centres its three buttons in it, so the
 * desktop shell's 40 vp keys fit on the buttons' centre line (Dart `desktopTitleRow`).
 */
const DECOR_HEIGHT = 52;

/**
 * The window's caption on 2in1 / free windows: the system title bar is hidden so the app's own ground runs to the
 * window's top edge, and only the system's three buttons stay, floating at the top right, centred in a
 * [DECOR_HEIGHT] strip. Dart gets the caption (`caption` → {active, height, buttonsRight, buttonsWidth, buttonsTop,
 * buttonsHeight} in vp) to keep its content clear of the buttons, to centre its title row on theirs, and to
 * turn that strip into the window's drag handle (`startMoving`, and `toggleMaximize` on a double tap). A change of
 * the button area is pushed as `captionChanged`.
 */
export class YoinWindowHost {
  private static win: window.Window | null = null;
  private static active = false;
  private static listeners: Array<() => void> = [];

  /** Called once the main window's content is loaded (EntryAbility). */
  static attach(win: window.Window, tries: number = 0): void {
    YoinWindowHost.win = win;
    if (deviceInfo.deviceType !== '2in1') {
      return;
    }
    try {
      win.setWindowDecorVisible(false);
      YoinWindowHost.active = true;
      YoinWindowHost.keepButtons(win);
      YoinWindowHost.setDecorHeight(win);
      win.on('windowTitleButtonRectChange', () => YoinWindowHost.notify());
      win.on('windowStatusChange', () => YoinWindowHost.notify());
      hilog.info(DOMAIN, TAG, 'caption: title bar hidden, buttons kept');
    } catch (e) {
      YoinWindowHost.active = false;
      // The content may not be up yet when the window first shows (1300002): try again shortly.
      if (tries < 8) {
        setTimeout(() => YoinWindowHost.attach(win, tries + 1), 250);
        return;
      }
      hilog.warn(DOMAIN, TAG, 'caption setup failed: %{public}s', JSON.stringify(e));
    }
    YoinWindowHost.notify();
  }

  /**
   * The minimise / maximise / close buttons in every window state, and the system's hover title bar if the window
   * does go full screen some other way (its own maximise, a keyboard shortcut): never a window with no way back.
   */
  private static keepButtons(win: window.Window): void {
    try {
      win.setWindowTitleButtonVisible(true, true, true);
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'setWindowTitleButtonVisible failed: %{public}s', JSON.stringify(e));
    }
    win.setTitleAndDockHoverShown(true, true).catch((e: BusinessError) => {
      hilog.warn(DOMAIN, TAG, 'setTitleAndDockHoverShown failed: %{public}d', e.code);
    });
  }

  /** The caption strip [DECOR_HEIGHT] tall (the system default, ~37, is shorter than the shell's 40 vp keys). */
  private static setDecorHeight(win: window.Window): void {
    try {
      win.setWindowDecorHeight(DECOR_HEIGHT);
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'setWindowDecorHeight failed: %{public}s', JSON.stringify(e));
    }
  }

  static onChange(listener: () => void): void {
    YoinWindowHost.listeners.push(listener);
  }

  private static notify(): void {
    YoinWindowHost.listeners.forEach((l) => l());
  }

  static caption(): Record<string, Any> {
    const win = YoinWindowHost.win;
    if (!YoinWindowHost.active || win === null) {
      return { 'active': false };
    }
    try {
      const rect = win.getTitleButtonRect();
      const fullScreen = win.getWindowStatus() === window.WindowStatusType.FULL_SCREEN;
      // getTitleButtonRect: `right` is the margin from the window's right edge, `top` from its top (vp).
      return {
        'active': !fullScreen,
        'height': Math.max(win.getWindowDecorHeight(), rect.top * 2 + rect.height),
        'buttonsRight': rect.right,
        'buttonsWidth': rect.width,
        'buttonsTop': rect.top,
        'buttonsHeight': rect.height,
      };
    } catch (e) {
      return { 'active': true, 'height': DECOR_HEIGHT, 'buttonsRight': 0, 'buttonsWidth': 160 };
    }
  }

  /** Now Playing holds the screen on while it plays (Android View.keepScreenOn). */
  static setKeepScreenOn(on: boolean): void {
    const win = YoinWindowHost.win;
    if (win === null) {
      return;
    }
    win.setWindowKeepScreenOn(on).catch((e: BusinessError) => {
      hilog.warn(DOMAIN, TAG, 'setWindowKeepScreenOn failed: %{public}d', e.code);
    });
  }

  /**
   * A system toast for news the app's own snackbar can't show (the app is behind the lock screen or 播控中心);
   * top-most so it sits above other windows.
   */
  static showToast(message: string): void {
    const win = YoinWindowHost.win;
    if (win === null || message.length === 0) {
      return;
    }
    try {
      win.getUIContext().getPromptAction().showToast({
        message: message,
        duration: TOAST_MS,
        showMode: promptAction.ToastShowMode.TOP_MOST
      });
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'showToast failed: %{public}s', JSON.stringify(e));
    }
  }

  /**
   * The default display's corner radius in vp (the largest of its four corners), for Settings › Appearance ›
   * Screen corners' "Match screen" (Android Display.getRoundedCorner). getRoundedCorner is API 23+ and only reports
   * panels whose product configuration defines a radius; anything else is null and the slider sets it by hand.
   */
  static screenCornerRadius(): number | null {
    if (deviceInfo.sdkApiVersion < 23) {
      return null;
    }
    try {
      const shown = display.getDefaultDisplaySync();
      const corners = shown.getRoundedCorner();
      let px = 0;
      for (const corner of corners) {
        px = Math.max(px, corner.radius);
      }
      if (px <= 0 || shown.densityPixels <= 0) {
        return null;
      }
      return px / shown.densityPixels;
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'getRoundedCorner failed: %{public}s', JSON.stringify(e));
      return null;
    }
  }

  /** The three buttons light over a dark page ([dark] true), dark over a light one, or the system's own way (null). */
  static setButtonsOver(dark: boolean | null): void {
    const win = YoinWindowHost.win;
    if (!YoinWindowHost.active || win === null) {
      return;
    }
    const mode = dark === null ? ConfigurationConstant.ColorMode.COLOR_MODE_NOT_SET
      : (dark ? ConfigurationConstant.ColorMode.COLOR_MODE_DARK : ConfigurationConstant.ColorMode.COLOR_MODE_LIGHT);
    try {
      const style = win.getDecorButtonStyle();
      style.colorMode = mode;
      win.setDecorButtonStyle(style);
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'setDecorButtonStyle failed: %{public}s', JSON.stringify(e));
    }
  }

  static startMoving(): void {
    YoinWindowHost.win?.startMoving().catch((e: BusinessError) => {
      hilog.warn(DOMAIN, TAG, 'startMoving failed: %{public}d', e.code);
    });
  }

  static toggleMaximize(): void {
    const win = YoinWindowHost.win;
    if (win === null) {
      return;
    }
    try {
      const status = win.getWindowStatus();
      if (status === window.WindowStatusType.MAXIMIZE || status === window.WindowStatusType.FULL_SCREEN) {
        win.recover().catch((e: BusinessError) => hilog.warn(DOMAIN, TAG, 'recover failed: %{public}d', e.code));
      } else {
        // EXIT_IMMERSIVE: a plain maximise that keeps the window buttons. The default (ENTER_IMMERSIVE) goes full
        // screen with the buttons hidden and no way back but the system's own gesture (MateBook Pro S, 12-14, verified
        // in the Compose experiment's docs/PC.md).
        win.maximize(window.MaximizePresentation.EXIT_IMMERSIVE)
          .catch((e: BusinessError) => hilog.warn(DOMAIN, TAG, 'maximize failed: %{public}d', e.code));
      }
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'toggleMaximize failed: %{public}s', JSON.stringify(e));
    }
  }
}

export default class YoinWindowPlugin implements FlutterPlugin, MethodCallHandler {
  private channel: MethodChannel | null = null;

  getUniqueClassName(): string {
    return 'YoinWindowPlugin';
  }

  onAttachedToEngine(binding: FlutterPluginBinding): void {
    this.channel = new MethodChannel(binding.getBinaryMessenger(), CHANNEL);
    this.channel.setMethodCallHandler(this);
    YoinWindowHost.onChange(() => this.channel?.invokeMethod('captionChanged', YoinWindowHost.caption()));
  }

  onDetachedFromEngine(binding: FlutterPluginBinding): void {
    this.channel?.setMethodCallHandler(null);
    this.channel = null;
  }

  onMethodCall(call: MethodCall, result: MethodResult): void {
    switch (call.method) {
      case 'caption':
        result.success(YoinWindowHost.caption());
        return;
      case 'screenCornerRadius':
        result.success(YoinWindowHost.screenCornerRadius());
        return;
      case 'startMoving':
        YoinWindowHost.startMoving();
        result.success(null);
        return;
      case 'toggleMaximize':
        YoinWindowHost.toggleMaximize();
        result.success(null);
        return;
      case 'setKeepScreenOn': {
        const on: Any = call.argument('on');
        YoinWindowHost.setKeepScreenOn(on === true);
        result.success(null);
        return;
      }
      case 'setButtonsOver': {
        const dark: Any = call.argument('dark');
        YoinWindowHost.setButtonsOver(typeof dark === 'boolean' ? dark as boolean : null);
        result.success(null);
        return;
      }
      case 'showToast': {
        const message: Any = call.argument('message');
        YoinWindowHost.showToast(typeof message === 'string' ? message as string : '');
        result.success(null);
        return;
      }
      default:
        result.notImplemented();
    }
  }
}
