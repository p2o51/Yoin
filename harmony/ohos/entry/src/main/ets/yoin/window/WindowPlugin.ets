import {
  Any,
  FlutterPlugin,
  FlutterPluginBinding,
  MethodCall,
  MethodCallHandler,
  MethodChannel,
  MethodResult
} from '@ohos/flutter_ohos';
import { common, ConfigurationConstant } from '@kit.AbilityKit';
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
 * A window that has just shown takes no caption or colour until its content is up (1300002): asked again this often,
 * this many times. Short, because the app holds its launch mark until the window has its final form.
 */
const RETRY_MS = 40;
const RETRIES = 60;

/**
 * The system puts a new window's title bar back about 40 ms after the first call that hides it (MateBook, API 26):
 * it counts as hidden once it has stayed so for this many looks, [RETRY_MS] apart ...
 */
const HIDDEN_LOOKS = 3;

/** ... and is looked after for this many more. */
const WATCH_LOOKS = 50;

/**
 * The window's caption on 2in1 / free windows: the system title bar is hidden so the app's own ground runs to the
 * window's top edge, and only the system's three buttons stay, floating at the top right, centred in a
 * [DECOR_HEIGHT] strip. Dart gets the caption (`caption` → {active, height, buttonsRight, buttonsWidth, buttonsTop,
 * buttonsHeight} in vp) to keep its content clear of the buttons, to centre its title row on theirs, and to
 * turn that strip into the window's drag handle (`startMoving`, and `toggleMaximize` on a double tap). A change of
 * the button area is pushed as `captionChanged`. Until the title bar is hidden the caption says `pending`.
 */
export class YoinWindowHost {
  private static win: window.Window | null = null;
  private static active = false;
  /** On a 2in1 the title bar is still to be hidden; elsewhere there is none to hide. */
  private static pending = deviceInfo.deviceType === '2in1';
  private static listeners: Array<() => void> = [];

  /** Called once the main window's content is loaded (EntryAbility). */
  static attach(win: window.Window, tries: number = 0): void {
    if (tries > 0 && YoinWindowHost.win !== win) {
      return; // Closed meanwhile.
    }
    YoinWindowHost.win = win;
    if (deviceInfo.deviceType !== '2in1') {
      return;
    }
    try {
      win.setWindowDecorVisible(false);
    } catch (e) {
      YoinWindowHost.active = false;
      // The content may not be up yet when the window first shows (1300002): try again shortly.
      if (tries < RETRIES) {
        setTimeout(() => YoinWindowHost.attach(win, tries + 1), RETRY_MS);
        return;
      }
      YoinWindowHost.pending = false;
      hilog.warn(DOMAIN, TAG, 'caption setup failed: %{public}s', JSON.stringify(e));
      YoinWindowHost.notify();
      return;
    }
    YoinWindowHost.keepHidden(win, 0, 0);
  }

  /** Looks after a title bar just hidden, hiding it again if the system put it back; settled once it stays away. */
  private static keepHidden(win: window.Window, looks: number, hidden: number): void {
    if (YoinWindowHost.win !== win) {
      return; // Closed meanwhile.
    }
    let stayed = hidden;
    try {
      if (win.getWindowDecorVisible()) {
        win.setWindowDecorVisible(false);
        stayed = 0;
      } else {
        stayed += 1;
      }
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'title bar check failed: %{public}s', JSON.stringify(e));
      stayed += 1;
    }
    if (!YoinWindowHost.active && (stayed >= HIDDEN_LOOKS || looks >= WATCH_LOOKS)) {
      YoinWindowHost.settle(win);
    }
    if (looks < WATCH_LOOKS) {
      setTimeout(() => YoinWindowHost.keepHidden(win, looks + 1, stayed), RETRY_MS);
    }
  }

  /** The title bar is gone: the buttons stay, and Dart hears of the caption. */
  private static settle(win: window.Window): void {
    YoinWindowHost.active = true;
    YoinWindowHost.pending = false;
    YoinWindowHost.keepButtons(win);
    YoinWindowHost.setDecorHeight(win);
    try {
      win.on('windowTitleButtonRectChange', () => YoinWindowHost.notify());
      win.on('windowStatusChange', () => YoinWindowHost.notify());
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'caption events failed: %{public}s', JSON.stringify(e));
    }
    hilog.info(DOMAIN, TAG, 'caption: title bar hidden, buttons kept');
    YoinWindowHost.notify();
  }

  /** The window went (the process may live on, playing): the next one starts with its title bar on again. */
  static detach(): void {
    YoinWindowHost.win = null;
    YoinWindowHost.active = false;
    YoinWindowHost.pending = deviceInfo.deviceType === '2in1';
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

  static offChange(listener: () => void): void {
    YoinWindowHost.listeners = YoinWindowHost.listeners.filter((l) => l !== listener);
  }

  private static notify(): void {
    YoinWindowHost.listeners.forEach((l) => l());
  }

  static caption(): Record<string, Any> {
    const win = YoinWindowHost.win;
    if (!YoinWindowHost.active || win === null) {
      return { 'active': false, 'pending': YoinWindowHost.pending };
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

/**
 * The system's start window (module.json5 `startWindowIcon` on `startWindowBackground`) and what stands behind the
 * app's own first frames. With `enable.remove.starting.window` the system keeps its start window until
 * `removeStartingWindow`, so it goes only once Dart has drawn the same picture and the window has its final form
 * (`releaseStartWindow`); should Dart never say so, the system takes it away by itself (5 s after the first frame).
 */
export class YoinStartWindow {
  private static stage: window.WindowStage | null = null;
  /** The running engine's launch splash has been on screen. */
  private static released = false;

  /** A window stage was made: its start window is up. */
  static bind(stage: window.WindowStage): void {
    YoinStartWindow.stage = stage;
  }

  static unbind(): void {
    YoinStartWindow.stage = null;
  }

  /** A new engine: its Dart has drawn nothing yet, whatever an earlier one in this process did. */
  static expectRelease(): void {
    YoinStartWindow.released = false;
  }

  /** The window shows. With the same Dart long running (a second window stage) nobody will ask: give it a frame or two. */
  static onShown(): void {
    if (YoinStartWindow.released) {
      setTimeout(() => YoinStartWindow.remove(), RETRY_MS * 3);
    }
  }

  /** Dart's launch splash is on screen in its place. */
  static release(): void {
    YoinStartWindow.released = true;
    YoinStartWindow.remove();
  }

  private static remove(): void {
    const stage = YoinStartWindow.stage;
    if (stage === null) {
      return;
    }
    try {
      stage.removeStartingWindow().catch((e: BusinessError) => {
        hilog.warn(DOMAIN, TAG, 'removeStartingWindow failed: %{public}d', e.code);
      });
    } catch (e) {
      hilog.warn(DOMAIN, TAG, 'removeStartingWindow failed: %{public}s', JSON.stringify(e));
    }
  }

  /** The window's own ground in the start window's colour: it shows before Flutter's first frame and in a resize. */
  static paintGround(win: window.Window, context: common.UIAbilityContext, tries: number = 0): void {
    try {
      const color = context.resourceManager.getColorSync($r('app.color.start_window_background').id);
      win.setWindowBackgroundColor(`#${(color >>> 0).toString(16).padStart(8, '0')}`);
    } catch (e) {
      if (tries < RETRIES) {
        setTimeout(() => YoinStartWindow.paintGround(win, context, tries + 1), RETRY_MS);
        return;
      }
      hilog.warn(DOMAIN, TAG, 'window ground failed: %{public}s', JSON.stringify(e));
    }
  }
}

export default class YoinWindowPlugin implements FlutterPlugin, MethodCallHandler {
  private channel: MethodChannel | null = null;
  private readonly captionChanged = (): void => {
    this.channel?.invokeMethod('captionChanged', YoinWindowHost.caption());
  };

  getUniqueClassName(): string {
    return 'YoinWindowPlugin';
  }

  onAttachedToEngine(binding: FlutterPluginBinding): void {
    this.channel = new MethodChannel(binding.getBinaryMessenger(), CHANNEL);
    this.channel.setMethodCallHandler(this);
    YoinWindowHost.onChange(this.captionChanged);
    YoinStartWindow.expectRelease();
  }

  onDetachedFromEngine(binding: FlutterPluginBinding): void {
    YoinWindowHost.offChange(this.captionChanged);
    this.channel?.setMethodCallHandler(null);
    this.channel = null;
  }

  onMethodCall(call: MethodCall, result: MethodResult): void {
    switch (call.method) {
      case 'caption':
        result.success(YoinWindowHost.caption());
        return;
      case 'releaseStartWindow':
        YoinStartWindow.release();
        result.success(null);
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
