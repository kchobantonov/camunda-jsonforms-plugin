import { expect, it, vi } from 'vitest';
import {
  resolveFormDefinition,
  formResourceReference,
  isFormDefinition,
} from '../src/core/resources';
it('resolves editor inline and referenced parts without implicit sidecar discovery', async () => {
  const read = vi.fn(async (name: string) => ({ type: 'object', title: name }));
  const model = await resolveFormDefinition(
    '/forms/start.form.json',
    {
      resources: { schema: './models/input.json' },
      config: { trim: true },
      data: { label: 'initial' },
      i18n: { en: {} },
    },
    read,
  );
  expect(read).toHaveBeenCalledWith('/forms/models/input.json');
  expect(model.config.trim).toBe(true);
  expect(model.data.label).toBe('initial');
  expect(isFormDefinition('/forms/start')).toBe(false);
});
it('rejects conflicting, duplicate, escaping and missing runtime references', async () => {
  const read = vi.fn(async () => {
    throw new Error('not found');
  });
  for (const reference of [
    '../secret.json',
    '/secret.json',
    'https://host/input.json',
    'a\\b.json',
    'input.js',
    'start.form.json',
  ])
    await expect(
      resolveFormDefinition('/forms/start.form.json', { resources: { schema: reference } }, read),
    ).rejects.toThrow();
  await expect(
    resolveFormDefinition(
      'start.form.json',
      { schema: {}, resources: { schema: 'missing.json' } },
      read,
    ),
  ).rejects.toThrow('inline');
  await expect(
    resolveFormDefinition(
      'start.form.json',
      { resources: { schema: 'same.json', data: 'same.json' } },
      async () => ({}),
    ),
  ).rejects.toThrow('different');
  expect(formResourceReference('forms/start.form.json', './schema.json')).toBe('forms/schema.json');
});

import { CamundaFormApi } from '../src/core/api';
import type { RestClient } from '../src/core/rest';
for (const mode of ['path', 'bundle']) {
  it(`loads a ${mode} definition and lets engine variables override model defaults`, async () => {
    const schema = {
      type: 'object',
      properties: { label: { type: 'string' }, optional: { type: 'string' } },
    };
    const config = { trim: true };
    const definition = {
      resources: { schema: 'model.json' },
      data: { label: 'default', optional: 'cleared' },
      config,
    };
    const fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/task/task/form'))
        return Response.json({
          key: `embedded:app:webjars/forms/jsonforms.html?${mode === 'path' ? 'path=/forms/start.form.json' : 'deployment=forms/start.form.json'}`,
        });
      if (url.includes('/form-variables'))
        return Response.json({
          label: { type: 'String', value: 'engine' },
          optional: { type: 'Null', value: null },
        });
      if (url.endsWith('/deployed-form'))
        return mode === 'fallback'
          ? new Response('', { status: 404 })
          : Response.json({ schema, data: definition.data, config });
      if (url.endsWith('/forms/start.form.json')) return Response.json(definition);
      if (url.endsWith('/forms/model.json')) return Response.json(schema);
      if (url.endsWith('/task/task')) return Response.json({ processDefinitionId: 'definition' });
      if (url.endsWith('/process-definition/definition'))
        return Response.json({ deploymentId: 'deployment' });
      if (url.endsWith('/deployment/deployment/resources'))
        return Response.json([
          { id: 'manifest', name: 'forms/start.form.json' },
          { id: 'schema', name: 'forms/model.json' },
        ]);
      if (url.endsWith('/resources/manifest/data')) return Response.json(definition);
      if (url.endsWith('/resources/schema/data')) return Response.json(schema);
      throw new Error(`Unexpected request: ${url}`);
    });
    const form = await new CamundaFormApi().loadForm({ fetch } as unknown as RestClient, {
      url: '/engine-rest',
      taskId: 'task',
    });
    expect(form.data).toEqual({ label: 'engine' });
    expect(form.config).toEqual(config);
    expect(form.schema).toEqual(schema);
    expect(fetch.mock.calls.some(([url]) => String(url).includes('.form.json.schema.json'))).toBe(
      false,
    );
  });
}

it('requires server resolution for manifest resources instead of changing resource authority on failure', async () => {
  const fetch = vi.fn(async (input: RequestInfo | URL) => {
    if (String(input).endsWith('/form'))
      return Response.json({
        key: 'embedded:app:webjars/forms/jsonforms.html?path=/forms/Input.form.json',
      });
    return new Response('', { status: 404 });
  });
  await expect(
    new CamundaFormApi().loadForm({ fetch } as unknown as RestClient, {
      url: '/engine-rest',
      taskId: 'task',
    }),
  ).rejects.toThrow();
  expect(fetch.mock.calls.map(([input]) => String(input))).toEqual([
    '/engine-rest/task/task/form',
    '/engine-rest/task/task/deployed-form',
  ]);
});
