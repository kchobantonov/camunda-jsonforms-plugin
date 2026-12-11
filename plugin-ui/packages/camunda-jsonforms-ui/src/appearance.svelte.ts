import { mount, unmount } from 'svelte';
import { normalizeShadcnDesignSystem } from '@chobantonov/jsonforms-svelte-shadcn';
import AppearanceView from './AppearanceView.svelte';
import type { CamundaElement } from './define';

export interface AppearanceValue {
  mode: 'system' | 'light' | 'dark';
  locale: string;
  designSystem: Record<string, any>;
  primaryColor: string;
  fontSize: number;
  density: 'comfortable' | 'compact';
  validationMode: 'ValidateAndShow' | 'ValidateAndHide' | 'NoValidation';
  showErrors: 'visited' | 'always';
  errorDisplay: 'inline' | 'none';
  errorPlacement: 'top' | 'bottom';
  customStyle: string;
}
export const defaultAppearance: AppearanceValue = {
  mode: 'system',
  locale: 'en',
  designSystem: normalizeShadcnDesignSystem(undefined),
  primaryColor: '',
  fontSize: 14,
  density: 'comfortable',
  validationMode: 'ValidateAndShow',
  showErrors: 'visited',
  errorDisplay: 'inline',
  errorPlacement: 'top',
  customStyle: '',
};
function normalize(value: Partial<AppearanceValue> = {}): AppearanceValue {
  value = Object.fromEntries(Object.entries(value ?? {}).filter(([, item]) => item !== undefined));
  return {
    ...defaultAppearance,
    ...value,
    mode: ['light', 'dark', 'system'].includes(value.mode ?? '') ? value.mode! : 'system',
    designSystem: normalizeShadcnDesignSystem(value.designSystem),
    fontSize: Math.min(22, Math.max(12, Number(value.fontSize) || 14)),
    primaryColor: /^#[\da-f]{6}$/i.test(value.primaryColor ?? '') ? value.primaryColor! : '',
    customStyle: typeof value.customStyle === 'string' ? value.customStyle : '',
  };
}
function hsl(hex: string) {
  const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255);
  const max = Math.max(r, g, b),
    min = Math.min(r, g, b),
    d = max - min,
    l = (max + min) / 2;
  const h = !d
    ? 0
    : max === r
      ? ((g - b) / d + 6) % 6
      : max === g
        ? (b - r) / d + 2
        : (r - g) / d + 4;
  return `${h * 60} ${d ? (d / (1 - Math.abs(2 * l - 1))) * 100 : 0}% ${l * 100}%`;
}
export function appearanceProperties(value: AppearanceValue, baseStyle = '') {
  return {
    mode: value.mode,
    locale: value.locale,
    designSystem: value.designSystem,
    validationMode: value.validationMode,
    errorDisplay: value.errorDisplay,
    errorPlacement: value.errorPlacement,
    customStyle: [
      baseStyle,
      `.camunda-form {font-size:${value.fontSize}px;} .camunda-form :is(input,textarea,select,button,[data-slot="label"]) {font-size:${value.fontSize}px;}`,
      value.density === 'compact'
        ? '.camunda-form :is([data-slot="input"],[data-slot="native-select"],[data-slot="select-trigger"]) {height:28px;min-height:28px;}'
        : '',
      value.primaryColor
        ? `[data-theme] {--primary:${hsl(value.primaryColor)};--ring:${hsl(value.primaryColor)};}`
        : '',
      value.customStyle,
    ]
      .filter(Boolean)
      .join('\n'),
  };
}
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
    private model = $state({ value: normalize(), message: '' });
    get value(): AppearanceValue {
      return structuredClone($state.snapshot(this.model.value));
    }
    set value(value: Partial<AppearanceValue>) {
      this.explicit = value ?? {};
      this.model.value = normalize(this.explicit);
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
        this.model.value = normalize({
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
      this.model.value = normalize(this.baseline);
      this.apply();
    }
  }
  customElements.define('camunda-jsonforms-appearance', AppearanceElement);
  return AppearanceElement;
}
