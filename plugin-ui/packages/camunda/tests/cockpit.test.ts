import { afterEach, expect, it, vi } from 'vitest';
import {
  configure,
  loadConfiguration,
} from '../../../../plugin/src/main/resources/plugin-webapp/jsonforms/app/plugin.js';
afterEach(() => vi.unstubAllGlobals());
it('configures the Cockpit form with engine/session bindings and explicit defaults', () => {
  vi.stubGlobal('window', {});
  vi.stubGlobal('document', {
    documentElement: { lang: 'bg' },
    querySelector: () => ({ nonce: 'host-nonce' }),
  });
  const form: any = { addEventListener: vi.fn() };
  configure(form, { engineApi: '/camunda/api/engine/engine/tenant/', CSRFToken: 'csrf-token' });
  expect(form.url).toBe('/camunda/api/engine/engine/tenant');
  expect(form.mode).toBe('light');
  expect(form.config).toMatchObject({
    restrict: true,
    trim: false,
    enableFilterErrorsBeforeTouch: true,
    filterErrorKeywordsBeforeTouch: ['required'],
    jsonformsExtended: { security: { allowScriptEvaluation: true } },
  });
  expect(form.locale).toBe('bg');
  expect(form.nonce).toBe('host-nonce');
  const [, init] = form.interceptors[0].request('/endpoint', { headers: { Existing: 'kept' } });
  expect(init.headers.get('X-XSRF-TOKEN')).toBe('csrf-token');
  expect(init.headers.get('Existing')).toBe('kept');
});
it('allows the host to turn off template execution without replacing the engine binding', () => {
  vi.stubGlobal('window', {
    camundaJsonFormsCockpit: {
      mode: 'dark',
      config: { trim: true, jsonformsExtended: { security: { allowScriptEvaluation: false } } },
      external: { help: 'host' },
    },
  });
  vi.stubGlobal('document', { documentElement: { lang: 'en' }, querySelector: () => null });
  const form: any = { addEventListener: vi.fn() };
  configure(form, { engineApi: '/engine' });
  expect(form.mode).toBe('dark');
  expect(form.config.trim).toBe(true);
  expect(form.config.jsonformsExtended.security.allowScriptEvaluation).toBe(false);
  expect(form.external.help).toBe('host');
});

it('merges YAML-provided defaults below browser host overrides', () => {
  vi.stubGlobal('window', {
    camundaJsonFormsCockpit: { config: { jsonformsExtended: { display: { compact: true } } } },
  });
  vi.stubGlobal('document', { documentElement: { lang: 'en' }, querySelector: () => null });
  const form: any = { addEventListener: vi.fn() };
  configure(
    form,
    { engineApi: '/engine' },
    {
      config: { trim: true, jsonformsExtended: { security: { allowScriptEvaluation: false } } },
    },
  );
  expect(form.config.trim).toBe(true);
  expect(form.config.restrict).toBe(true);
  expect(form.config.jsonformsExtended.security.allowScriptEvaluation).toBe(false);
  expect(form.config.jsonformsExtended.display.compact).toBe(true);
});

it('loads the server config as same-origin JSON and surfaces failures', async () => {
  vi.stubGlobal('window', {});
  vi.stubGlobal('document', { documentElement: { lang: 'en' } });
  const fetch = vi.fn().mockResolvedValue(Response.json({ config: { trim: true } }));
  vi.stubGlobal('fetch', fetch);
  expect(await loadConfiguration()).toEqual({ config: { trim: true } });
  const [url, options] = fetch.mock.calls[0];
  expect(String(url).endsWith('/config')).toBe(true);
  expect(options).toMatchObject({ credentials: 'same-origin', cache: 'no-store' });
  fetch.mockResolvedValueOnce(new Response('', { status: 500 }));
  await expect(loadConfiguration()).rejects.toThrow('configuration (500)');
});

it('allows Cockpit to explicitly override touched-field filtering', () => {
  vi.stubGlobal('window', {});
  vi.stubGlobal('document', { documentElement: { lang: 'en' }, querySelector: () => null });
  const form: any = { addEventListener: vi.fn() };
  configure(form, { engineApi: '/engine' }, { config: { enableFilterErrorsBeforeTouch: false } });
  expect(form.config.enableFilterErrorsBeforeTouch).toBe(false);
});
