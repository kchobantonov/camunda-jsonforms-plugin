import { afterEach, expect, it, vi } from 'vitest';
import source from '../../../../plugin/src/main/resources/META-INF/resources/webjars/forms/jsonforms.html?raw';
afterEach(() => {
  document.body.replaceChildren();
  vi.unstubAllGlobals();
});
it('waits for upgrade, merges server config and navigates only after accepted submission', async () => {
  document.body.innerHTML =
    '<script type="application/json" src="/custom/camunda/app/tasklist/scripts/jsonforms/form/camunda-jsonforms-form.js"></script>' +
    '<form id="task-form-camunda-jsonforms-form"><camunda-jsonforms-form id="camunda-jsonforms-form"></camunda-jsonforms-form></form>';
  const form = document.getElementById('camunda-jsonforms-form') as any;
  let loaded!: () => void;
  const dismiss = vi.fn();
  const refresh = vi.fn();
  const script = source.match(
    /<script cam-script type="text\/form-script">([\s\S]*?)<\/script>/,
  )![1];
  vi.stubGlobal(
    'fetch',
    vi.fn(async () =>
      Response.json({
        trim: true,
        jsonformsExtended: { security: { allowScriptEvaluation: false } },
      }),
    ),
  );
  let locale = 'de';
  const listeners: Record<string, () => void> = {};
  const stopLocale = vi.fn();
  new Function('camForm', '$scope', 'inject', 'angular', script)(
    {
      taskId: 'task',
      on: (_name: string, callback: () => void) => {
        loaded = callback;
      },
    },
    {
      options: {},
      $on: (name: string, callback: () => void) => {
        listeners[name] = callback;
        return stopLocale;
      },
    },
    (parameters: any[]) =>
      parameters.at(-1)(
        { appUri: () => '/engine-rest' },
        { defaults: { xsrfCookieName: 'XSRF-TOKEN', xsrfHeaderName: 'X-XSRF-TOKEN' } },
        { use: () => locale },
      ),
    { element: () => ({ scope: () => ({ dismissTask: dismiss }) }) },
  );
  loaded();
  expect(form.interceptors).toBeUndefined();
  class FormStub extends HTMLElement {
    refresh = refresh;
  }
  customElements.define('camunda-jsonforms-form', FormStub);
  await vi.waitFor(() => expect(form.taskId).toBe('task'));
  expect(form.locale).toBe('de');
  expect(String(vi.mocked(fetch).mock.calls[0][0])).toBe(
    location.origin + '/custom/camunda/app/tasklist/scripts/jsonforms/config.json',
  );
  const requestCount = vi.mocked(fetch).mock.calls.length;
  locale = 'en';
  listeners.$translateChangeSuccess();
  expect(form.locale).toBe('en');
  expect(fetch).toHaveBeenCalledTimes(requestCount);
  listeners.$destroy();
  expect(stopLocale).toHaveBeenCalledTimes(1);
  expect(form.config.restrict).toBe(true);
  expect(form.config.enableFilterErrorsBeforeTouch).toBe(true);
  expect(form.config.filterErrorKeywordsBeforeTouch).toEqual(['required']);
  expect(form.config.trim).toBe(true);
  expect(form.config.jsonformsExtended.security.allowScriptEvaluation).toBe(false);
  form.dispatchEvent(new CustomEvent('submit-response', { detail: [Response.json({})] }));
  expect(dismiss).not.toHaveBeenCalled();
  form.dispatchEvent(
    new CustomEvent('submission-accepted', { detail: { action: 'camunda:submit', stale: true } }),
  );
  expect(dismiss).not.toHaveBeenCalled();
  form.dispatchEvent(
    new CustomEvent('submission-accepted', { detail: { action: 'camunda:resolve', stale: false } }),
  );
  await vi.waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  form.dispatchEvent(
    new CustomEvent('submission-accepted', { detail: { action: 'camunda:submit', stale: false } }),
  );
  expect(dismiss).toHaveBeenCalledTimes(1);
  vi.mocked(globalThis.fetch).mockResolvedValueOnce(new Response('', { status: 404 }));
  form.dispatchEvent(
    new CustomEvent('submission-accepted', { detail: { action: 'camunda:error', stale: false } }),
  );
  await vi.waitFor(() => expect(dismiss).toHaveBeenCalledTimes(2));
});
