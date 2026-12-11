import { expect, it } from 'vitest';
import { resolveSchemaPointer } from '../src/core/schema';
import { schemaAdmitsNull } from '../src/core/variables';

it('decodes slash and tilde escapes in schema paths in the correct order', () => {
  const property = { type: ['string', 'null'] };
  const root = { properties: { 'a/b~c': property, '~1': { type: 'string' } } };
  expect(resolveSchemaPointer(root, '#/properties/a~1b~0c')).toBe(property);
  expect(resolveSchemaPointer(root, '#/properties/~01')).toBe(root.properties['~1']);
  expect(schemaAdmitsNull({ $ref: '#/properties/a~1b~0c' }, root)).toBe(true);
});

it('returns undefined when a schema path has missing intermediate properties', () => {
  expect(resolveSchemaPointer({}, '#/properties/missing/type')).toBeUndefined();
});

import { redactWriteOnly } from '../src/core/schema';
it('redacts nested refs, alternatives and arrays without mutating source data', () => {
  const schema = {
    definitions: { entry: { properties: { secret: { writeOnly: true } } } },
    properties: {
      profile: { $ref: '#/definitions/entry' },
      entries: { items: { $ref: '#/definitions/entry' } },
      settings: { anyOf: [{ properties: { token: { writeOnly: true } } }, {}] },
    },
  };
  const value = {
    profile: { label: 'Visible', secret: 'Hidden' },
    entries: [{ secret: 'Hidden', label: 'Visible' }],
    settings: { token: 'Hidden', enabled: true },
  };
  expect(redactWriteOnly(value, schema)).toEqual({
    profile: { label: 'Visible' },
    entries: [{ label: 'Visible' }],
    settings: { enabled: true },
  });
  expect(value.profile.secret).toBe('Hidden');
});
it('withholds values when a reference cannot be resolved safely', () => {
  expect(redactWriteOnly({ secret: 'Hidden' }, { $dynamicRef: '#entry' })).toBeUndefined();
  expect(
    redactWriteOnly({ secret: 'Hidden' }, { $ref: 'https://schemas.invalid/input' }),
  ).toBeUndefined();
});
it('retains ordinary data when non-read applicators contain no private fields', () => {
  const schema = {
    type: 'object',
    properties: { label: { type: 'string' } },
    dependentSchemas: { label: { required: ['label'] } },
    not: { type: 'null' },
  };
  expect(redactWriteOnly({ label: 'Visible' }, schema)).toEqual({ label: 'Visible' });
});
