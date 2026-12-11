import { afterEach, expect, it, vi } from 'vitest';
import { define } from '../../camunda-jsonforms-workflow/src/define';
import type { AppearanceElement } from '../types/appearance';

afterEach(() => {
  document.body.replaceChildren();
  vi.unstubAllGlobals();
});

it('imports registration without defining tags and supports independent custom tags', () => {
  expect(customElements.get('camunda-jsonforms-workflow')).toBeUndefined();
  expect(customElements.get('camunda-jsonforms-appearance')).toBeUndefined();
  const First = define('first-custom-workflow', { url: '/first' });
  const Appearance = customElements.get('camunda-jsonforms-appearance');
  expect(Appearance).toBeDefined();
  const Second = define('second-custom-workflow', { url: '/second' });
  expect(new First().url).toBe('/first');
  expect(new Second().url).toBe('/second');
  expect(First).not.toBe(Second);
  expect(customElements.get('camunda-jsonforms-appearance')).toBe(Appearance);
  expect(define('first-custom-workflow', { url: '/ignored' })).toBe(First);
  expect(new First().url).toBe('/first');
});

it('lets attributes and properties override defaults and restores defaults when cleared', () => {
  const Workflow = define('overridden-custom-workflow', {
    url: '/default-engine',
    readonly: true,
    dark: true,
    config: { nested: { kept: true, label: 'default' } },
  });
  const form = new Workflow();
  expect(form.mode).toBe('dark');
  form.dark = false;
  expect(form.mode).toBe('light');
  form.dark = undefined;
  expect(form.mode).toBe('dark');
  form.setAttribute('url', '/attribute-engine');
  expect(form.url).toBe('/attribute-engine');
  form.url = '/property-engine';
  expect(form.url).toBe('/property-engine');
  form.removeAttribute('url');
  expect(form.url).toBe('/default-engine');
  form.setAttribute('readonly', 'false');
  expect(form.readonly).toBe(false);
  form.removeAttribute('readonly');
  expect(form.readonly).toBe(true);
  form.config = { nested: { label: 'instance' } };
  expect(form.config).toEqual({ nested: { kept: true, label: 'instance' } });
  form.config = undefined;
  expect(form.config).toEqual({ nested: { kept: true, label: 'default' } });
});

it('isolates mutable defaults per instance while preserving interceptor callbacks', () => {
  const request = vi.fn(
    (input: RequestInfo | URL, init?: RequestInit): [RequestInfo | URL, RequestInit?] => [
      input,
      init,
    ],
  );
  const defaults = {
    config: { nested: { label: 'original' } },
    variables: { names: ['first'] },
    interceptors: [{ request }],
  };
  const Workflow = define('isolated-custom-workflow', defaults);
  defaults.config.nested.label = 'changed after registration';
  const first = new Workflow();
  const second = new Workflow();
  (first.config!.nested as { label: string }).label = 'first only';
  (first.variables!.names as string[]).push('second');
  expect(second.config).toEqual({ nested: { label: 'original' } });
  expect(second.variables).toEqual({ names: ['first'] });
  expect(second.interceptors![0].request).toBe(request);
});

it('replays properties assigned before registration over the default options', async () => {
  const form = document.createElement('preconfigured-custom-workflow') as HTMLElement & {
    url: string;
  };
  form.url = '/before-upgrade';
  document.body.append(form);
  define('preconfigured-custom-workflow', { url: '/registration-default' });
  await vi.waitFor(() => expect(form.shadowRoot).toBeTruthy());
  expect(form.url).toBe('/before-upgrade');
});

it('uses the registered engine URL for requests and allows a per-element override', async () => {
  const fetch = vi.fn(async (_input: RequestInfo | URL) =>
    Response.json({ id: 'instance', definitionId: 'definition', suspended: true }),
  );
  vi.stubGlobal('fetch', fetch);
  const Workflow = define('request-custom-workflow', {
    url: '/registered-engine',
    processInstanceId: 'instance',
  });
  const form = new Workflow();
  document.body.append(form);
  await vi.waitFor(() => expect(fetch).toHaveBeenCalled());
  expect(String(fetch.mock.calls[0][0])).toContain('/registered-engine/process-instance/instance');
  form.url = '/override-engine';
  await vi.waitFor(() =>
    expect(
      fetch.mock.calls.some(([input]) =>
        String(input).includes('/override-engine/process-instance/instance'),
      ),
    ).toBe(true),
  );
});

it('lets the automatically registered appearance panel control a custom workflow tag', async () => {
  const Workflow = define('styled-custom-workflow', { mode: 'light' });
  const workflow = new Workflow();
  const appearance = document.createElement('camunda-jsonforms-appearance') as AppearanceElement;
  appearance.target = workflow;
  document.body.append(workflow, appearance);
  await vi.waitFor(() => expect(appearance.target).toBe(workflow));
  appearance.value = { mode: 'dark' };
  await vi.waitFor(() => expect(workflow.mode).toBe('dark'));
});
