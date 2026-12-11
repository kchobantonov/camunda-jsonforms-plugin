import { normalizeShadcnDesignSystem } from '@chobantonov/jsonforms-svelte-shadcn';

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
export function normalizeAppearance(value: Partial<AppearanceValue> = {}): AppearanceValue {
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
