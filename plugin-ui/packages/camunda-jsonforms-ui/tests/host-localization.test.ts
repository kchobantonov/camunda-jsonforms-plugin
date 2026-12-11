import { expect, it } from 'vitest';
import { en } from '../node_modules/@chobantonov/jsonforms-svelte-renderer-common/dist/locale/en.js';
import german from '../src/locales/renderer-de.json';
import { hostMessages, hostMessage, activeHostLocale } from '../src/host-i18n.js';
import { hostedCatalogs, hostedText, hostedError } from '../src/host-localization';

it('covers the complete host and renderer catalogs with matching interpolation parameters', () => {
  expect(Object.keys(hostMessages.de).sort()).toEqual(Object.keys(hostMessages.en).sort());
  expect(Object.keys(german).sort()).toEqual(Object.keys(en).sort());
  const parameters = (value: string) =>
    [...value.matchAll(/\{([^{}]+)\}/g)].map((match) => match[1]).sort();
  for (const [key, value] of Object.entries(en)) {
    expect(parameters(german[key as keyof typeof german]), key).toEqual(parameters(value));
  }
  for (const key of Object.keys(hostMessages.en) as (keyof typeof hostMessages.en)[]) {
    expect(parameters(hostMessages.de[key]), key).toEqual(parameters(hostMessages.en[key]));
  }
});
it('uses the app language, falls back to English, and respects authored catalogs', () => {
  expect(activeHostLocale({ translate: { use: () => 'de' } })).toBe('de');
  expect(hostMessage('de-DE', 'started', { id: '<id>' })).toBe(
    'Prozessinstanz <id> wurde gestartet.',
  );
  expect(hostMessage('fr', 'refresh')).toBe('Refresh');
  expect(hostedText('de', 'refresh', 'Refresh')).toBe('Aktualisieren');
  expect(hostedText('de-DE', 'refresh', 'Refresh')).toBe('Aktualisieren');
  expect(
    hostedText('de', 'refresh', 'Refresh', { de: { 'camundaForms.refresh': 'Neu laden' } }),
  ).toBe('Neu laden');
  expect(
    hostedCatalogs({ de: { 'password.show': 'Eigenes Passwort anzeigen' } }).de['password.show'],
  ).toBe('Eigenes Passwort anzeigen');
  expect(
    hostedError({ code: 'TASK_SUSPENDED', kind: 'suspended', message: 'Suspended' }, 'de'),
  ).toBe(hostMessages.de.taskSuspended);
  expect(
    hostedError(
      { code: 'BUSINESS_RULE', kind: 'validation', message: 'Authored business message' },
      'de',
    ),
  ).toBe('Authored business message');
});
