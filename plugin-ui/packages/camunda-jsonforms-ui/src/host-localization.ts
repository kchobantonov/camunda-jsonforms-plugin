import { createCatalogTranslator } from '@chobantonov/jsonforms-svelte-renderer-common';
import { mergeConfiguration } from './configuration';
import { hostMessages } from './host-i18n.js';
import germanRenderer from './locales/renderer-de.json';
const chrome = (messages: Record<string, string>) =>
  Object.fromEntries(
    Object.entries(messages).map(([key, value]) => ['camundaForms.' + key, value]),
  );
export const hostCatalogs = {
  en: chrome(hostMessages.en),
  de: { ...germanRenderer, ...chrome(hostMessages.de) },
};
export function hostedCatalogs(...overrides: any[]) {
  return overrides.reduce((base, value) => mergeConfiguration(base, value), hostCatalogs);
}
export function hostedText(
  locale: string,
  key: string,
  fallback: string,
  overrides?: any,
  params?: Record<string, unknown>,
) {
  return (
    createCatalogTranslator(locale, hostedCatalogs(overrides))(
      'camundaForms.' + key,
      fallback,
      params,
    ) ?? fallback
  );
}
export function hostedError(
  error: { code: string; kind: string; message: string },
  locale: string,
  overrides?: any,
) {
  let key: string | undefined = (
    {
      TASK_SUSPENDED: 'taskSuspended',
      PROCESS_DEFINITION_SUSPENDED: 'definitionSuspended',
      START_OUTCOME_UNKNOWN: 'unknownStart',
      INVALID_PROCESS_INSTANCE_RESPONSE: 'missingInstanceId',
      INVALID_CAMUNDA_FORM_CONFIG: 'invalidConfiguration',
      MISSING_JSONFORMS_SCHEMA: 'missingSchema',
      MISSING_JSONFORMS_UISCHEMA: 'missingUi',
      UNSUPPORTED_ACTION: 'unsupportedAction',
    } as Record<string, string>
  )[error.code];
  if (!key && error.code.startsWith('INVALID_CAMUNDA_FORM_KEY')) key = 'invalidFormKey';
  if (!key && error.code.startsWith('RETRIEVE_')) key = 'retrieveData';
  if (!key && error.code.startsWith('INVALID_')) key = 'invalidResource';
  key ??= (
    {
      unauthenticated: 'unauthenticated',
      forbidden: 'forbidden',
      network: 'network',
      server: 'server',
      unavailable: 'network',
    } as Record<string, string>
  )[error.kind];
  // Engine/business validation messages arrive in Accept-Language and retain
  // their content. This catalog translates messages owned by our host.
  return key ? hostedText(locale, key, error.message, overrides) : error.message;
}
