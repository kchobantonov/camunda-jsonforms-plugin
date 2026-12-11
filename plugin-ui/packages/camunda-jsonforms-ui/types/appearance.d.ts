import type { CamundaElement } from './element.js';
export interface AppearanceValue {
  mode: 'system' | 'light' | 'dark';
  locale: string;
  designSystem: Record<string, unknown>;
  primaryColor: string;
  fontSize: number;
  density: 'comfortable' | 'compact';
  validationMode: 'ValidateAndShow' | 'ValidateAndHide' | 'NoValidation';
  showErrors: 'visited' | 'always';
  errorDisplay: 'inline' | 'none';
  errorPlacement: 'top' | 'bottom';
  customStyle: string;
}
export interface AppearanceElement extends HTMLElement {
  value: Partial<AppearanceValue>;
  target?: CamundaElement;
  reset(): void;
}
declare global {
  interface HTMLElementTagNameMap {
    'camunda-jsonforms-appearance': AppearanceElement;
  }
}

export declare function registerAppearanceElement(): CustomElementConstructor;
