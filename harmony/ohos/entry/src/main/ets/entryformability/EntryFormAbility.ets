import { formBindingData, FormExtensionAbility, formInfo } from '@kit.FormKit';
import { Want } from '@kit.AbilityKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { BindingWithFds, CardStore, PLAY_FORM } from '../yoin/cards/CardStore';

const DOMAIN = 0x5901;
const TAG = 'YoinCards';

/** A Memories card's `message` (MemoryCard.ets): 换一张 / Shuffle, or a timeline cover ([index] in the daily order). */
interface MemoryMessage {
  op?: string;
  index?: number;
}

/**
 * Yoin's service cards (form_config.json: Continue playing and Memories). The content is written by the app
 * (CardsPlugin → CardStore) on play, pause, a song change and when memories change; this extension answers
 * "what does a newly placed card show", turns Memories' day at midnight (scheduledUpdateTime), takes each
 * Memories card's own Shuffle without waking the app, and keeps the list of placed cards so the app can refresh them.
 */
export default class EntryFormAbility extends FormExtensionAbility {
  onAddForm(want: Want): formBindingData.FormBindingData {
    const params = want.parameters ?? {};
    const formId = `${params[formInfo.FormParam.IDENTITY_KEY] ?? ''}`;
    const dimension = Number(params[formInfo.FormParam.DIMENSION_KEY] ?? formInfo.FormDimension.Dimension_2_2);
    const name = `${params[formInfo.FormParam.NAME_KEY] ?? PLAY_FORM}`;
    // The picker's preview is a temporary card: with nothing written yet it shows a sample, never a blank card.
    const temporary = params[formInfo.FormParam.TEMPORARY_KEY] === true;
    hilog.info(DOMAIN, TAG, 'card placed: %{public}s, dimension %{public}d%{public}s', name, dimension,
      temporary ? ' (preview)' : '');
    if (formId.length > 0) {
      try {
        CardStore.addForm(this.context, formId, dimension, name);
      } catch (e) {
        hilog.warn(DOMAIN, TAG, 'card not recorded: %{public}s', JSON.stringify(e));
      }
    }
    let b: BindingWithFds;
    try {
      b = CardStore.bindingFor(this.context, name, dimension, formId, temporary);
    } catch (e) {
      // Unreadable data must not fail the card (or the picker's preview): the sample layout instead.
      hilog.warn(DOMAIN, TAG, 'card data unreadable: %{public}s', JSON.stringify(e));
      b = CardStore.sampleBinding(name, dimension);
    }
    // The system reads the images after this returns.
    setTimeout(() => CardStore.closeFds(b.fds), 5000);
    return b.binding;
  }

  onUpdateForm(formId: string): void {
    CardStore.refreshOne(this.context, formId);
  }

  onRemoveForm(formId: string): void {
    CardStore.removeForm(this.context, formId);
  }

  /** The previewed card was added: from the sample to the listener's own data. */
  onCastToNormalForm(formId: string): void {
    CardStore.refreshOne(this.context, formId);
  }

  onChangeFormVisibility(newStatus: Record<string, number>): void {
  }

  onFormEvent(formId: string, message: string): void {
    let m: MemoryMessage = {};
    try {
      m = JSON.parse(message) as MemoryMessage;
    } catch (e) {
      return;
    }
    // Each card keeps its own offset (Android: per widget), so two cards can show two memories.
    if (m.op === 'shuffle') {
      CardStore.shuffleMemory(this.context, formId);
    } else if (m.op === 'show' && typeof m.index === 'number') {
      CardStore.showMemory(this.context, formId, m.index);
    } else {
      return;
    }
    CardStore.refreshOne(this.context, formId);
  }

  onAcquireFormState(want: Want): formInfo.FormState {
    return formInfo.FormState.READY;
  }
}
