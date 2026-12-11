import { expect, it, vi } from 'vitest';
import { resolveUserChoices } from '../src/core/lookups';
it('loads authorized Camunda users as schema choices without mutating deployed resources', async () => {
  const schema = { type: 'object', properties: { reviewer: { type: 'string' } } };
  const fetch = vi.fn(async () =>
    Response.json([{ id: 'ada', firstName: 'Ada', lastName: 'Lovelace' }]),
  );
  const result = await resolveUserChoices({ fetch } as any, '/engine-rest', schema, {
    type: 'Control',
    scope: '#/properties/reviewer',
    options: { camunda: { users: true } },
  } as any);
  expect(result.properties?.reviewer).toMatchObject({
    oneOf: [{ const: 'ada', title: 'Ada Lovelace' }],
  });
  expect(schema.properties.reviewer).not.toHaveProperty('oneOf');
  expect(fetch).toHaveBeenCalledWith('/engine-rest/user', undefined);
});
