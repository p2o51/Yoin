import { AbilityConstant, Want } from '@kit.AbilityKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { FlutterAbility, FlutterEngine } from '@ohos/flutter_ohos';
import { GeneratedPluginRegistrant } from '../plugins/GeneratedPluginRegistrant';
import { setQaSilent } from '../yoin/playback/PlaybackEngine';
import { YoinPlaybackHost } from '../yoin/playback/PlaybackHost';
import YoinPlaybackPlugin from '../yoin/playback/PlaybackPlugin';
import { YOIN_ACTION_KEY, YOIN_ACTION_OPEN_NOW_PLAYING } from '../yoin/playback/SystemSession';
import YoinStoragePlugin from '../yoin/storage/StoragePlugin';
import YoinI18nPlugin from '../yoin/i18n/I18nPlugin';
import YoinAppleMusicAuthPlugin from '../yoin/applemusic/AppleMusicAuthPlugin';
import YoinCardsPlugin, { CARD_PLAY_METHOD, CardsHost } from '../yoin/cards/CardsPlugin';
import YoinWindowPlugin, { YoinWindowHost } from '../yoin/window/WindowPlugin';
import YoinNetworkPlugin from '../yoin/network/NetworkPlugin';
import YoinSharePlugin from '../yoin/share/SharePlugin';
import YoinCloudSyncPlugin from '../yoin/sync/CloudSyncPlugin';
import YoinHapticsPlugin from '../yoin/haptics/HapticsPlugin';
import YoinSensorsPlugin from '../yoin/sensors/SensorsPlugin';
import YoinTransferPlugin, { TransferTaps } from '../yoin/background/TransferPlugin';
import YoinCastPlugin from '../yoin/cast/CastPlugin';
import YoinAudioPlugin from '../yoin/audio/AudioPlugin';
import YoinContinueOnPlugin, { ContinueOnHost } from '../yoin/continueon/ContinueOnPlugin';
import YoinPosturePlugin, { YoinPostureHost } from '../yoin/posture/PosturePlugin';
import YoinMotionPlugin from '../yoin/motion/MotionPlugin';
import { amProbeFlags, maybeRunAmProbe } from '../yoin/spike/AmProbe';
import { amPhase1Param, maybeRunAmPhase1 } from '../yoin/spike/AmPhase1';
import { window } from '@kit.ArkUI';
import { rpc } from '@kit.IPCKit';
import { EnginePlayerEvents, EnginePlayers } from '../yoin/playback/EnginePlayer';
import { AM_SCHEME, AmPlayer } from '../yoin/spike/AmPlayer';

export default class EntryAbility extends FlutterAbility {
  configureFlutterEngine(flutterEngine: FlutterEngine) {
    super.configureFlutterEngine(flutterEngine)
    GeneratedPluginRegistrant.registerWith(flutterEngine)
    // Yoin's own native modules (playback needs the UIAbility context for AVSession and the continuous task).
    YoinPlaybackHost.bind(this.context)
    flutterEngine.getPlugins()?.add(new YoinPlaybackPlugin(this.context))
    flutterEngine.getPlugins()?.add(new YoinStoragePlugin())
    flutterEngine.getPlugins()?.add(new YoinI18nPlugin())
    flutterEngine.getPlugins()?.add(new YoinAppleMusicAuthPlugin())
    flutterEngine.getPlugins()?.add(new YoinCardsPlugin(this.context))
    flutterEngine.getPlugins()?.add(new YoinWindowPlugin())
    flutterEngine.getPlugins()?.add(new YoinNetworkPlugin())
    flutterEngine.getPlugins()?.add(new YoinSharePlugin(this.context))
    flutterEngine.getPlugins()?.add(new YoinCloudSyncPlugin(this.context))
    flutterEngine.getPlugins()?.add(new YoinHapticsPlugin())
    flutterEngine.getPlugins()?.add(new YoinSensorsPlugin())
    // Downloads keep running behind other apps (a data-transfer continuous task with their progress).
    flutterEngine.getPlugins()?.add(new YoinTransferPlugin(this.context))
    flutterEngine.getPlugins()?.add(new YoinCastPlugin(this.context))
    flutterEngine.getPlugins()?.add(new YoinContinueOnPlugin())
    // Fold status, crease and side cutouts: Tabletop and the landscape Button Group (yoin/posture).
    flutterEngine.getPlugins()?.add(new YoinPosturePlugin())
    // The output (streaming quality's Auto), spatial audio and the volume keys while a DLNA speaker plays.
    flutterEngine.getPlugins()?.add(new YoinAudioPlugin(this.context))
    // The system's reduce motion (减弱动画, animator duration scale 0, power saving): the app root's disableAnimations (yoin/motion).
    flutterEngine.getPlugins()?.add(new YoinMotionPlugin(this.context))
  }

  /** Whether this ability's window already has Flutter's page (a hot continuation must not load it twice). */
  private windowContentLoaded = false

  /**
   * 2in1 / free windows: once the content is up, the system title bar gives way to the app's own ground (only the
   * three buttons stay); Dart keeps clear of them and drags the window from that strip (yoin/window).
   */
  onWindowStageCreate(windowStage: window.WindowStage) {
    super.onWindowStageCreate(windowStage)
    this.windowContentLoaded = true
    let attached = false
    windowStage.on('windowStageEvent', (event: window.WindowStageEventType) => {
      if (attached || event !== window.WindowStageEventType.SHOWN) {
        return
      }
      attached = true
      YoinWindowHost.attach(windowStage.getMainWindowSync())
      YoinPostureHost.attach(windowStage.getMainWindowSync())
    })
  }

  /**
   * Started by app continuation (Continue On, launchReason CONTINUATION): the system calls this instead of
   * onWindowStageCreate, cold and hot. Cold, the window is empty: load Flutter's page as a normal start does. Hot,
   * Flutter's page is already up and must not be loaded twice; the cursor came through onNewWant.
   */
  onWindowStageRestore(windowStage: window.WindowStage): void {
    if (!this.windowContentLoaded) {
      this.onWindowStageCreate(windowStage)
    }
  }

  /** The window went: a later restore (continuation) has to load Flutter's page again. */
  onWindowStageDestroy(): void {
    this.windowContentLoaded = false
    super.onWindowStageDestroy()
  }

  /** Continue On, the device handing off: the song's cursor into the wantParam (ContinueOnPlugin.ets). */
  onContinue(wantParam: Record<string, Object>): Promise<AbilityConstant.OnContinueResult> {
    return ContinueOnHost.fillHandoff(wantParam)
  }

  onForeground(): void {
    super.onForeground()
    // Offered or not, as Dart last said (the system may reset a mission's continue state).
    ContinueOnHost.applyState()
    // A card play's fallback page opens in place from here on (and one waiting for the front opens now).
    CardsHost.setForeground(true)
  }

  onBackground(): void {
    super.onBackground()
    CardsHost.setForeground(false)
  }

  /** Cold start from Yoin's 播控中心 / lock-screen card: open Now Playing once Dart listens. */
  onCreate(want: Want, launchParam: AbilityConstant.LaunchParam) {
    // Personal build (spike): `yoin-am:` queue items play through Apple's decryptor (docs/applemusic.md).
    const ctx = this.context
    EnginePlayers.register(AM_SCHEME, (events: EnginePlayerEvents) => AmPlayer.create(events, ctx))
    super.onCreate(want, launchParam)
    ContinueOnHost.bind(this.context)
    ContinueOnHost.deliverFrom(want, launchParam)
    applyQaFlags(want)
    CardsHost.deliverFrom(want)
    // The Play card's play key (postCardAction 'call'): started for it, this ability stays in the background with
    // no window; Dart runs all the same (FlutterAbility starts it in onCreate) and plays.
    try {
      this.callee.on(CARD_PLAY_METHOD, (data: rpc.MessageSequence) => CardsHost.deliverCall(data))
    } catch (e) {
      hilog.warn(0x5901, 'YoinAbility', 'card callee failed: %{public}s', JSON.stringify(e))
    }
    // A playlist restore's notification: its backup's page.
    TransferTaps.deliverFrom(want)
    this.amProbe = amProbeFlags(want) !== undefined
    this.amProbe = amProbeFlags(want) !== undefined || amPhase1Param(want) !== undefined
    maybeRunAmProbe(want)
    maybeRunAmPhase1(want, this.context)
    if (wantsNowPlaying(want)) {
      YoinPlaybackHost.bind(this.context).requestOpenNowPlaying()
    }
  }

  /** EntryAbility is a singleton: a card tap while running arrives here. */
  onNewWant(want: Want, launchParams: AbilityConstant.LaunchParam): void {
    super.onNewWant(want, launchParams)
    ContinueOnHost.deliverFrom(want, launchParams)
    applyQaFlags(want)
    CardsHost.deliverFrom(want)
    TransferTaps.deliverFrom(want)
    maybeRunAmProbe(want)
    maybeRunAmPhase1(want, this.context)
    if (wantsNowPlaying(want)) {
      YoinPlaybackHost.bind(this.context).requestOpenNowPlaying()
    }
  }

  private amProbe = false

  /** Spike only: keep the screen on while the Apple Music probe launch is up. */
  onWindowStageCreate(windowStage: window.WindowStage): void {
    super.onWindowStageCreate(windowStage)
    if (this.amProbe) {
      windowStage.getMainWindow().then((w: window.Window) => w.setWindowKeepScreenOn(true))
        .catch((e: BusinessError) => hilog.warn(0x5901, 'YoinAbility', 'keepScreenOn failed: %{public}d', e.code))
    }
  }

  onDestroy() {
    try {
      this.callee.off(CARD_PLAY_METHOD)
    } catch (e) {
      hilog.warn(0x5901, 'YoinAbility', 'card callee off failed: %{public}s', JSON.stringify(e))
    }
    super.onDestroy()
    // Playback is process-level: it carries on while the user wants sound, else it is torn down here.
    YoinPlaybackHost.onAbilityDestroy(this.context)
  }

  /**
   * Back at the root (Home / Library): go to the background like Android's task-to-back, never terminate the
   * ability, so the music keeps playing.
   */
  popSystemNavigator(): boolean {
    this.context.moveAbilityToBackground().catch((e: BusinessError) => {
      hilog.warn(0x5901, 'YoinAbility', 'moveAbilityToBackground failed: %{public}d', e.code)
    })
    return true
  }
}

function wantsNowPlaying(want: Want): boolean {
  const params = want.parameters
  return params !== undefined && params[YOIN_ACTION_KEY] === YOIN_ACTION_OPEN_NOW_PLAYING
}

/** QA launches (scripts/device.sh) pass yoinQaSilent=true: play muted. Absent = normal sound. */
function applyQaFlags(want: Want): void {
  const params = want.parameters
  if (params !== undefined && params['yoinQaSilent'] === true) {
    setQaSilent(true)
  } else if (isHomeScreenLaunch(want)) {
    // Opened from its icon: a person is listening, whatever an earlier QA launch in this process set.
    setQaSilent(false)
  }
}

/** The launcher starts the main ability with the home action / entity (module.json5 skills). */
function isHomeScreenLaunch(want: Want): boolean {
  const entities = want.entities ?? []
  const home = want.action === 'action.system.home' || entities.indexOf('entity.system.home') >= 0
  hilog.info(0x5901, 'YoinAbility', 'launch want: action=%{public}s home=%{public}s', want.action ?? '-', `${home}`)
  return home
}
