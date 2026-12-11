import { expect, it } from 'vitest';
import { formConfiguration } from '../src/configuration';
it('merges model config below host overrides without granting file-authored script trust', () => {
  const model = {
    trim: true,
    jsonformsExtended: { security: { allowScriptEvaluation: true }, dynamic: { enabled: true } },
  };
  const settings = { restrict: true };
  const result = formConfiguration(model, settings, { trim: false });
  expect(result.trim).toBe(false);
  expect(result.restrict).toBe(true);
  expect(result.jsonformsExtended.dynamic.enabled).toBe(true);
  expect(result.jsonformsExtended.security).toBeUndefined();
  expect(model.jsonformsExtended.security.allowScriptEvaluation).toBe(true);
  expect(
    formConfiguration(
      model,
      {},
      { jsonformsExtended: { security: { allowScriptEvaluation: true } } },
    ).jsonformsExtended.security.allowScriptEvaluation,
  ).toBe(true);
});

import { unplacedErrors } from '../src/configuration';
import Ajv from 'ajv';
it('summarizes root, hidden and unmapped errors while leaving visible field errors on controls', () => {
  const errors = ['visible', 'hidden', 'other'].map((name) => ({
    keyword: 'required',
    instancePath: '',
    params: { missingProperty: name },
    message: name,
    schemaPath: '',
  }));
  const ui = {
    type: 'VerticalLayout',
    elements: [
      { type: 'Control', scope: '#/properties/visible' },
      {
        type: 'Control',
        scope: '#/properties/hidden',
        rule: {
          effect: 'HIDE',
          condition: { scope: '#/properties/hidden', schema: { const: 'yes' } },
        },
      },
    ],
  };
  expect(
    unplacedErrors(errors, ui, { hidden: 'yes' }, new Ajv()).map((error) => error.message),
  ).toEqual(['hidden', 'other']);
});
