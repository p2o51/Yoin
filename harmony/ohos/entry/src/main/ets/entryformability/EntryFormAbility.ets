import { formBindingData, FormExtensionAbility, formInfo } from '@kit.FormKit';
import { Want } from '@kit.AbilityKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { CardStore, MEMORY_FORM, PLAY_FORM } from '../yoin/cards/CardStore';

const DOMAIN = 0x5901;
const TAG = 'YoinCards';

/** A Memories card's `message` (MemoryCard.ets): 换一张 / Shuffle, or a timeline cover. */
interface MemoryMessage {
  op?: string;
  index?: number;
}

/**
 * Yoin's service cards (form_config.json: Continue playing and Memories). The content is written by the app
 * (CardsPlugin → CardStore) on play, pause, a song change and when memories change; this extension answers
 * "what does a newly placed card show", turns Memories' day at midnight (scheduledUpdateTime), takes the
 * Memories card's Shuffle without waking the app, and keeps the list of placed cards so the app can refresh them.
 */
export default class EntryFormAbility extends FormExtensionAbility {
  onAddForm(want: Want): formBindingData.FormBindingData {
    const params = want.parameters ?? {};
    const formId = `${params[formInfo.FormParam.IDENTITY_KEY] ?? ''}`;
    const dimension = Number(params[formInfo.FormParam.DIMENSION_KEY] ?? formInfo.FormDimension.Dimension_2_2);
    const name = `${params[formInfo.FormParam.NAME_KEY] ?? PLAY_FORM}`;
    hilog.info(DOMAIN, TAG, 'card placed: %{public}s, dimension %{public}d', name, dimension);
    if (formId.length > 0) {
      CardStore.addForm(this.context, formId, dimension, name);
    }
    const b = CardStore.bindingFor(this.context, name, dimension);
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

  onCastToNormalForm(formId: string): void {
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
    if (m.op === 'shuffle') {
      CardStore.shuffleMemory(this.context);
    } else if (m.op === 'show' && typeof m.index === 'number') {
      CardStore.showMemory(this.context, m.index);
    } else {
      return;
    }
    // Every Memories card shows the same memory.
    CardStore.refreshAll(this.context, MEMORY_FORM);
  }

  onAcquireFormState(want: Want): formInfo.FormState {
    return formInfo.FormState.READY;
  }
}
