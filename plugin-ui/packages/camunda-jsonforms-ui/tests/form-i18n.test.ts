import { expect, it, vi } from 'vitest';
import { defaultErrorTranslator, getCombinedErrorMessage } from '@jsonforms/core';
import { createFormTranslator } from '../src/form-i18n';

it('allows optional validation lookups to fall through without missing-key warnings', () => {
  const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
  try {
    const translate = createFormTranslator('en', { en: {} });
    const error = {
      keyword: 'required',
      instancePath: '',
      schemaPath: '#/required',
      params: { missingProperty: 'confirmed' },
      message: "must have required property 'confirmed'",
    };
    expect(getCombinedErrorMessage([error], defaultErrorTranslator, translate)).toBe(
      'is a required property',
    );
    expect(
      defaultErrorTranslator(
        { ...error, keyword: 'custom', message: 'Business validation failed' },
        translate,
      ),
    ).toBe('Business validation failed');
    expect(warn).not.toHaveBeenCalled();
    expect(translate('missing.authored.key')).toBeUndefined();
    expect(warn).toHaveBeenCalledWith('i18n.missingKey', expect.anything());
  } finally {
    warn.mockRestore();
  }
});

it('preserves authored validation translations and interpolation', () => {
  const translate = createFormTranslator('de', {
    de: {
      'confirmed.error.required': 'Bitte {missingProperty} bestätigen.',
      'error.minimum': '',
    },
  });
  expect(
    translate('confirmed.error.required', undefined, {
      error: { params: { missingProperty: 'confirmed' } },
    }),
  ).toBe('Bitte confirmed bestätigen.');
  expect(translate('error.minimum', undefined, { error: {} })).toBe('');
});
