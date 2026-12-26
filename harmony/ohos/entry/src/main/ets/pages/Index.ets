
import common from '@ohos.app.ability.common';
import { curves } from '@kit.ArkUI';
import { FlutterPage } from '@ohos/flutter_ohos'
import { AppleMusicAuthView } from '../yoin/applemusic/AppleMusicAuthView'
import { AppleMusicAuthHost } from '../yoin/applemusic/AppleMusicAuthHost'
import { OpenInHost } from '../yoin/openin/OpenInPlugin'

let storage = LocalStorage.getShared()
const EVENT_BACK_PRESS = 'EVENT_BACK_PRESS'

@Entry(storage)
@Component
struct Index {
  private context = getContext(this) as common.UIAbilityContext
  @LocalStorageLink('viewId') viewId: string = "";
  // The ArkWeb Apple Music sign-in overlay (AppleMusicAuthHost toggles the
  // AppStorage key 'yoinAmAuthActive', AM_AUTH_ACTIVE).
  @StorageLink('yoinAmAuthActive') amAuthActive: boolean = false;
  @StorageLink('yoinReducedMotion') reducedMotion: boolean = false;
  // Open in Yoin's Paste card: the system PasteButton over Flutter's card, where Dart placed its slot (OpenInHost).
  @StorageLink('yoinPasteActive') pasteActive: boolean = false;
  @StorageLink('yoinPasteX') pasteX: number = 0;
  @StorageLink('yoinPasteY') pasteY: number = 0;
  @StorageLink('yoinPasteHeight') pasteHeight: number = 40;
  @StorageLink('yoinPasteBackground') pasteBackground: number = 0xFF000000;
  @StorageLink('yoinPasteForeground') pasteForeground: number = 0xFFFFFFFF;
  // The Inbox drop area's 粘贴 (YOI-97): its own PasteButton, over the drop area's slot (OpenInHost.showInboxPaste).
  @StorageLink('yoinInboxPasteActive') inboxPasteActive: boolean = false;
  @StorageLink('yoinInboxPasteX') inboxPasteX: number = 0;
  @StorageLink('yoinInboxPasteY') inboxPasteY: number = 0;
  @StorageLink('yoinInboxPasteHeight') inboxPasteHeight: number = 48;
  @StorageLink('yoinInboxPasteBackground') inboxPasteBackground: number = 0xFF000000;
  @StorageLink('yoinInboxPasteForeground') inboxPasteForeground: number = 0xFFFFFFFF;
  // The pill's own measures (vp, its text scaling included), so the button stands in exactly its size.
  @StorageLink('yoinInboxPasteFontSize') inboxPasteFontSize: number = 14;
  @StorageLink('yoinInboxPasteFontWeight') inboxPasteFontWeight: number = 500;
  @StorageLink('yoinInboxPasteIconSize') inboxPasteIconSize: number = 18;
  @StorageLink('yoinInboxPasteGap') inboxPasteGap: number = 8;
  @StorageLink('yoinInboxPastePadding') inboxPastePadding: number = 16;

  private authOverlayTransition(): TransitionEffect {
    if (this.reducedMotion) {
      return TransitionEffect.OPACITY.animation({ duration: 150, curve: Curve.EaseOut })
    }
    return TransitionEffect.asymmetric(
      TransitionEffect.OPACITY
        .combine(TransitionEffect.translate({ y: 40 }))
        .combine(TransitionEffect.scale({ x: 0.97, y: 0.97 }))
        .animation({ curve: curves.springMotion(0.38, 0.88) }),
      TransitionEffect.OPACITY
        .combine(TransitionEffect.translate({ y: 28 }))
        .combine(TransitionEffect.scale({ x: 0.98, y: 0.98 }))
        .animation({ curve: curves.springMotion(0.32, 0.92) }),
    )
  }

  build() {
    Stack() {
      Column() {
        FlutterPage({ viewId: this.viewId })
      }
      if (this.pasteActive && !this.amAuthActive) {
        // The security control reads the pasteboard on the user's tap without READ_PASTEBOARD.
        PasteButton({ icon: PasteIconStyle.LINES, text: PasteDescription.PASTE, buttonType: ButtonType.Capsule })
          .position({ x: this.pasteX, y: this.pasteY })
          .height(this.pasteHeight)
          .backgroundColor(this.pasteBackground)
          .fontColor(this.pasteForeground)
          .iconColor(this.pasteForeground)
          .onClick((event: ClickEvent, result: PasteButtonOnClickResult) => {
            OpenInHost.onPasteClick(result)
          })
      }
      if (this.inboxPasteActive && !this.pasteActive && !this.amAuthActive) {
        // Pictures (or text) from the pasteboard into the Inbox, read on the user's tap without READ_PASTEBOARD.
        PasteButton({ icon: PasteIconStyle.LINES, text: PasteDescription.PASTE, buttonType: ButtonType.Capsule })
          .position({ x: this.inboxPasteX, y: this.inboxPasteY })
          .height(this.inboxPasteHeight)
          .backgroundColor(this.inboxPasteBackground)
          .fontColor(this.inboxPasteForeground)
          .iconColor(this.inboxPasteForeground)
          .fontSize(`${this.inboxPasteFontSize}vp`)
          .fontWeight(this.inboxPasteFontWeight)
          .iconSize(this.inboxPasteIconSize)
          .textIconSpace(this.inboxPasteGap)
          .padding({ left: this.inboxPastePadding, right: this.inboxPastePadding })
          .onClick((event: ClickEvent, result: PasteButtonOnClickResult) => {
            OpenInHost.onInboxPasteClick(result)
          })
      }
      if (this.amAuthActive) {
        AppleMusicAuthView()
          .transition(this.authOverlayTransition())
      }
    }
    .width('100%')
    .height('100%')
  }

  onBackPress(): boolean {
    // Back during sign-in cancels it instead of leaving the Flutter screen.
    if (this.amAuthActive) {
      AppleMusicAuthHost.cancel()
      return true
    }
    this.context.eventHub.emit(EVENT_BACK_PRESS)
    return true
  }
}
