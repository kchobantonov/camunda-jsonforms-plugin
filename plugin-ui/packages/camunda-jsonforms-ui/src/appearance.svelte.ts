import { mount, unmount } from 'svelte';
import AppearanceView from './AppearanceView.svelte';
import type { CamundaElement } from './define';
import {
  appearanceProperties,
  normalizeAppearance,
  type AppearanceValue,
} from './appearance-model';
export { appearanceProperties, defaultAppearance, type AppearanceValue } from './appearance-model';

export function registerAppearanceElement() {
  if (customElements.get('camunda-jsonforms-appearance'))
    return customElements.get('camunda-jsonforms-appearance')!;
  class AppearanceElement extends HTMLElement {
    static observedAttributes = ['for', 'storage-key'];
    private component?: ReturnType<typeof mount>;
    private targetElement?: CamundaElement;
    private explicitTarget?: CamundaElement;
    private baseline?: Partial<AppearanceValue>;
    private baseStyle = '';
    private explicit: Partial<AppearanceValue> = {};
    private model = $state({ value: normalizeAppearance(), message: '' });
    get value(): AppearanceValue {
      return structuredClone($state.snapshot(this.model.value));
    }
    set value(value: Partial<AppearanceValue>) {
      this.explicit = value ?? {};
      this.model.value = normalizeAppearance(this.explicit);
      if (this.isConnected) this.apply();
    }
    get target() {
      return this.targetElement;
    }
    set target(value: CamundaElement | undefined) {
      this.explicitTarget = value;
      if (this.isConnected) this.bind();
    }
    connectedCallback() {
      if (!this.shadowRoot) this.attachShadow({ mode: 'open' });
      this.component = mount(AppearanceView, {
        target: this.shadowRoot!,
        props: { model: this.model, change: () => this.apply(), reset: () => this.reset() },
      });
      queueMicrotask(() => this.bind());
    }
    disconnectedCallback() {
      if (this.component) void unmount(this.component);
      this.component = undefined;
    }
    attributeChangedCallback(name: string) {
      if (name === 'storage-key') this.baseline = undefined;
      if (this.isConnected) queueMicrotask(() => this.bind());
    }
    private bind() {
      const target =
        this.explicitTarget ??
        (document.getElementById(this.getAttribute('for') ?? '') as CamundaElement | null);
      if (!target) {
        this.model.message =
          'Choose a form or workflow element with the for attribute or target property.';
        return;
      }
      if (!customElements.get(target.localName)) {
        void customElements.whenDefined(target.localName).then(() => {
          if (this.isConnected) this.bind();
        });
        return;
      }
      if (target !== this.targetElement || !this.baseline) {
        this.targetElement = target;
        this.baseStyle = target.customStyle ?? '';
        this.baseline = {
          mode: target.mode as AppearanceValue['mode'],
          locale: target.locale,
          designSystem: target.designSystem,
          validationMode: target.validationMode,
          errorDisplay: target.errorDisplay,
          errorPlacement: target.errorPlacement,
        };
        let saved = {};
        try {
          const key = this.getAttribute('storage-key');
          if (key) saved = JSON.parse(localStorage.getItem(key) ?? '{}');
        } catch {
          /* Storage can be unavailable in embedded hosts. */
        }
        this.model.value = normalizeAppearance({
          ...Object.fromEntries(Object.entries(this.baseline).filter(([, v]) => v !== undefined)),
          ...saved,
          ...this.explicit,
        });
      }
      this.apply();
    }
    private apply() {
      if (!this.targetElement) return;
      const value = this.value;
      Object.assign(this.targetElement, appearanceProperties(value, this.baseStyle));
      this.targetElement.config = {
        ...this.targetElement.config,
        enableFilterErrorsBeforeTouch: value.showErrors === 'visited',
      };
      try {
        const key = this.getAttribute('storage-key');
        if (key) localStorage.setItem(key, JSON.stringify(value));
      } catch {
        /* Appearance still works without storage. */
      }
      this.model.message = '';
      this.dispatchEvent(
        new CustomEvent('appearance-change', { detail: value, bubbles: true, composed: true }),
      );
    }
    reset() {
      this.model.value = normalizeAppearance(this.baseline);
      this.apply();
    }
  }
  customElements.define('camunda-jsonforms-appearance', AppearanceElement);
  return AppearanceElement;
}
