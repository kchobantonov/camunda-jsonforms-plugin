import { afterEach, expect, it, vi } from 'vitest';
import { page } from 'vitest/browser';
import { registerFormElement } from '../src/define';
import cockpitCss from '../../../../plugin/src/main/resources/plugin-webapp/jsonforms/app/plugin.css?inline';
import plugins, {
  createRenderer,
} from '../../../../plugin/src/main/resources/plugin-webapp/jsonforms/app/plugin.js';

let dispose: (() => void) | undefined;
afterEach(() => {
  dispose?.();
  document.body.replaceChildren();
  vi.unstubAllGlobals();
});
function fixture(definition = false) {
  const activityTree = {
    childActivityInstances: [{ id: 'last-task' }],
    childTransitionInstances: [{ id: 'transition' }],
  };
  const scope = {
    processInstance: { definitionId: 'definition' },
    processData: {
      $providers: { get: vi.fn(() => ({ get: () => activityTree })) },
      changed: vi.fn(),
      set: vi.fn(() => {
        throw new Error('[dataDepend] Cannot set value, was using factory');
      }),
    },
    $evalAsync: vi.fn((run: () => void) => run()),
  };
  registerFormElement();
  const engine = { active: ['a', 'b'], suspended: false, ended: false };
  const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
    const url = String(input);
    if (url.endsWith('/config')) return Response.json({});
    if (init?.method?.toLowerCase() === 'post') {
      const task = url.match(/\/task\/([^/]+)\/submit-form/);
      if (task) engine.active = engine.active.filter((id) => id !== task[1]);
      return task ? new Response(null, { status: 204 }) : Response.json({ id: 'started' });
    }
    if (url.endsWith('/startForm')) return Response.json({ key: 'form?deployment=forms/input' });
    if (url.endsWith('/process-definition/definition')) return Response.json({ id: 'definition' });
    if (url.includes('/history/'))
      return Response.json({ endTime: '2026-01-01', state: 'COMPLETED' });
    if (url.includes('/process-instance?processInstanceIds='))
      return Response.json(engine.ended ? [] : [{ id: 'instance', suspended: engine.suspended }]);
    if (url.includes('/task?'))
      return Response.json(
        engine.active.map((id) => ({
          id,
          name: 'Task ' + id,
          assignee: id === 'a' ? 'demo' : null,
          formKey: 'form?deployment=forms/input',
        })),
      );
    if (url.includes('/form-variables')) return Response.json({});
    if (url.endsWith('/deployed-form') || url.endsWith('/deployed-start-form'))
      return Response.json({
        'forms/input.schema.json': {
          type: 'object',
          properties: { name: { type: 'string' }, dueDate: { type: 'string', format: 'date' } },
        },
        'forms/input.uischema.json': {
          type: 'VerticalLayout',
          elements: [
            { type: 'Control', scope: '#/properties/name' },
            { type: 'Control', scope: '#/properties/dueDate' },
            { type: 'Button', label: 'Submit form', action: 'camunda:submit' },
          ],
        },
      });
    const task = url.match(/\/task\/([^/]+)(\/form)?$/);
    if (task) {
      if (!engine.active.includes(task[1])) return new Response('{}', { status: 404 });
      return Response.json(task[2] ? { key: 'form?deployment=forms/input' } : { id: task[1] });
    }
    throw new Error('Unexpected request ' + url);
  });
  vi.stubGlobal('fetch', fetch);
  const node = document.createElement('div');
  document.body.append(node);
  const style = document.createElement('style');
  style.textContent = cockpitCss;
  document.body.append(style);
  dispose = createRenderer(async () => ({}))(
    node,
    {
      api: { engineApi: '/engine-rest', CSRFToken: 'token' },
      ...(definition ? { processDefinitionId: 'definition' } : { processInstanceId: 'instance' }),
    },
    scope,
  );
  const root = () => node.firstElementChild!;
  const overlay = () => document.querySelector('[data-jsonforms-cockpit-overlay]')!;
  return { engine, fetch, node, root, overlay, scope, activityTree };
}
it('keeps the JSON Forms tab labels and opens start forms only on demand in a Cockpit drawer', async () => {
  expect(plugins.map((plugin) => plugin.properties.label)).toEqual(['JSON Forms', 'JSON Forms']);
  const f = fixture(true);
  await expect
    .element(page.getByRole('button', { name: 'Start an instance', exact: true }))
    .toBeVisible();
  expect(f.overlay().querySelector('camunda-jsonforms-form')).toBeNull();
  expect(f.fetch.mock.calls.some(([url]) => String(url).includes('/deployed-start-form'))).toBe(
    false,
  );
  expect(f.root().shadowRoot).toBeNull();
  expect(f.root().querySelector('button')!.classList.contains('btn-primary')).toBe(true);
  expect(f.root().textContent).not.toContain('Refresh');
  await page.getByRole('button', { name: 'Start an instance', exact: true }).click();
  await expect
    .element(page.getByRole('dialog', { name: 'Start an instance', exact: true }))
    .toBeVisible();
  await expect.element(page.getByRole('textbox').first()).toBeVisible();
  expect(f.overlay().shadowRoot).toBeNull();
  expect(f.overlay().querySelector('.jsonforms-cockpit-drawer')).toBeTruthy();
  expect(f.overlay().querySelector('header button')!.classList.contains('btn-default')).toBe(true);
  await page.getByRole('button', { name: 'Choose date', exact: true }).click();
  await expect.element(page.getByRole('grid')).toBeVisible();
  expect(f.overlay().parentNode).toBe(document.body);
  await page.getByRole('button', { name: 'Choose date', exact: true }).click();

  await page.getByRole('button', { name: 'Submit form', exact: true }).click();
  await expect.element(page.getByRole('link', { name: 'Open process instance' })).toBeVisible();
  expect(f.overlay().querySelector('camunda-jsonforms-form')).toBeNull();
  expect(f.root().querySelector('[role="alert"]')!.textContent).toContain(
    'Started process instance started.',
  );
  expect(f.root().querySelector('a')!.textContent).toBe('Open it');
  await expect
    .element(page.getByRole('button', { name: 'Start an instance', exact: true }))
    .toBeVisible();
  expect(f.root().querySelector('a')!.getAttribute('href')).toBe(
    '#/process-instance/started/runtime',
  );
  expect(f.fetch.mock.calls.filter(([, init]) => init?.method === 'post')).toHaveLength(1);
  expect(f.scope.processData.changed).not.toHaveBeenCalled();
  expect(f.scope.processData.set).not.toHaveBeenCalled();
});
it('lists parallel tasks, opens the selected task, then refreshes after acceptance', async () => {
  const f = fixture();
  await expect
    .element(page.getByRole('button', { name: 'Open form', exact: true }).nth(1))
    .toBeVisible();
  const rows = f.root().querySelectorAll('tbody tr');
  expect(rows[0].querySelectorAll('td')[0].textContent).toBe('Task a');
  expect(rows[0].querySelectorAll('td')[1].textContent).toBe('demo');
  expect(rows[1].querySelectorAll('td')[1].textContent).toBe('');
  expect(f.overlay().querySelector('camunda-jsonforms-form')).toBeNull();
  await page.getByRole('button', { name: 'Open form', exact: true }).nth(1).click();
  await expect.element(page.getByRole('textbox').first()).toBeVisible();
  expect(f.overlay().querySelector('camunda-jsonforms-form')!.taskId).toBe('b');
  await page.getByRole('button', { name: 'Submit form', exact: true }).click();
  await vi.waitFor(() => expect(f.engine.active).toEqual(['a']));
  await vi.waitFor(() => expect(f.root().querySelectorAll('tbody tr')).toHaveLength(1));
  expect(f.overlay().querySelector('camunda-jsonforms-form')).toBeNull();
  const count = f.fetch.mock.calls.length;
  window.dispatchEvent(new Event('blur'));
  document.dispatchEvent(new Event('visibilitychange'));
  window.dispatchEvent(new Event('focus'));
  await new Promise((resolve) => setTimeout(resolve, 30));
  expect(f.fetch).toHaveBeenCalledTimes(count);
});
it('closes a stale task form and refreshes the list without submitting another task', async () => {
  const f = fixture();
  await expect
    .element(page.getByRole('button', { name: 'Open form', exact: true }).nth(1))
    .toBeVisible();
  await page.getByRole('button', { name: 'Open form', exact: true }).first().click();
  await expect.element(page.getByRole('textbox').first()).toBeVisible();
  f.engine.active = ['b'];
  await page.getByRole('button', { name: 'Submit form', exact: true }).click();
  await vi.waitFor(() => expect(f.root().querySelectorAll('tbody tr')).toHaveLength(1));
  expect(f.root().textContent).toContain('Task b');
  expect(f.overlay().querySelector('camunda-jsonforms-form')).toBeNull();
  expect(f.fetch.mock.calls.some(([, init]) => init?.method === 'post')).toBe(false);
  expect(f.scope.processData.changed).not.toHaveBeenCalled();
  expect(f.scope.processData.set).not.toHaveBeenCalled();
});
it('refreshes suspension and completion states without mounting a form', async () => {
  const f = fixture();
  await expect
    .element(page.getByRole('button', { name: 'Open form', exact: true }).first())
    .toBeVisible();
  f.engine.suspended = true;
  await page.getByRole('button', { name: 'Refresh', exact: true }).click();
  await vi.waitFor(() =>
    expect(f.root().textContent).toContain('This process instance is suspended'),
  );
  f.engine.ended = true;
  await page.getByRole('button', { name: 'Refresh', exact: true }).click();
  await vi.waitFor(() => expect(f.root().textContent).toContain('Process completed.'));
  expect(f.overlay().querySelector('camunda-jsonforms-form')).toBeNull();
});

it('removes the page-level panel and form when the Cockpit tab unmounts', async () => {
  const f = fixture();
  await expect
    .element(page.getByRole('button', { name: 'Open form', exact: true }).first())
    .toBeVisible();
  await page.getByRole('button', { name: 'Open form', exact: true }).first().click();
  await expect.element(page.getByRole('textbox').first()).toBeVisible();
  dispose?.();
  expect(document.querySelector('[data-jsonforms-cockpit-overlay]')).toBeNull();
  expect(f.node.childElementCount).toBe(0);
});

it('follows the Cockpit language without recreating an open form or requesting data', async () => {
  let locale = 'de';
  let change!: () => void;
  const stop = vi.fn();
  vi.stubGlobal('angular', {
    element: () => ({
      injector: () => ({
        get: (name: string) =>
          name === '$translate'
            ? { use: () => locale }
            : {
                $on: (_event: string, callback: () => void) => {
                  change = callback;
                  return stop;
                },
              },
      }),
    }),
  });
  const f = fixture(true);
  await expect
    .element(page.getByRole('button', { name: 'Instanz starten', exact: true }))
    .toBeVisible();
  await page.getByRole('button', { name: 'Instanz starten', exact: true }).click();
  await expect.element(page.getByRole('textbox').first()).toBeVisible();
  const form = f.overlay().querySelector('camunda-jsonforms-form')!;
  expect(form.locale).toBe('de');
  await expect
    .element(page.getByRole('button', { name: 'Datum auswählen', exact: true }))
    .toBeVisible();
  const count = f.fetch.mock.calls.length;
  locale = 'en';
  change();
  await expect.element(page.getByRole('button', { name: 'Close', exact: true })).toBeVisible();
  expect(f.overlay().querySelector('camunda-jsonforms-form')).toBe(form);
  expect(form.locale).toBe('en');
  expect(f.fetch).toHaveBeenCalledTimes(count);
  locale = 'de';
  change();
  await page.getByRole('button', { name: 'Submit form', exact: true }).click();
  await expect.element(page.getByRole('link', { name: 'Prozessinstanz öffnen' })).toBeVisible();
  expect(f.root().querySelector('a')!.textContent).toBe('Öffnen');
  expect(f.root().textContent).toContain('Prozessinstanz started wurde gestartet.');
  dispose?.();
  expect(stop).toHaveBeenCalled();
});

it('keeps the host drawer open during submission and closes safely after a known failure', async () => {
  const f = fixture(true);
  await page.getByRole('button', { name: 'Start an instance', exact: true }).click();
  await expect.element(page.getByRole('textbox').first()).toBeVisible();
  const form = f.overlay().querySelector('camunda-jsonforms-form')!;
  const close = page.getByRole('button', { name: 'Close', exact: true });
  form.dispatchEvent(new CustomEvent('submit-request'));
  await expect.element(close).toBeDisabled();
  document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
  expect(f.overlay().querySelector('camunda-jsonforms-form')).toBe(form);
  form.dispatchEvent(new CustomEvent('submit-error', { detail: [null, { status: 400 }] }));
  await close.click();
  expect(f.overlay().querySelector('camunda-jsonforms-form')).toBeNull();
  expect(document.body.style.overflow).toBe('');
  await page.getByRole('button', { name: 'Start an instance', exact: true }).click();
  await expect.element(page.getByRole('textbox').first()).toBeVisible();
  document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
  expect(f.overlay().querySelector('camunda-jsonforms-form')).toBeNull();
});

it('refreshes Cockpit token data after accepted tasks and clears it after final completion', async () => {
  const f = fixture();
  const { scope } = f;
  await expect
    .element(page.getByRole('button', { name: 'Open form', exact: true }).first())
    .toBeVisible();
  expect(scope.processData.changed).not.toHaveBeenCalled();
  await page.getByRole('button', { name: 'Open form', exact: true }).first().click();
  await expect.element(page.getByRole('textbox').first()).toBeVisible();
  await page.getByRole('button', { name: 'Submit form', exact: true }).click();
  await vi.waitFor(() =>
    expect(scope.processData.changed).toHaveBeenCalledWith('activityInstances'),
  );
  expect(scope.processData.changed).toHaveBeenCalledTimes(1);
  await page.getByRole('button', { name: 'Open form', exact: true }).click();
  await expect.element(page.getByRole('textbox').first()).toBeVisible();
  f.engine.ended = true;
  await page.getByRole('button', { name: 'Submit form', exact: true }).click();
  await vi.waitFor(() =>
    expect(scope.processData.changed).toHaveBeenCalledWith('activityInstanceTree'),
  );
  expect(scope.processData.set).not.toHaveBeenCalled();
  expect(scope.processData.$providers.get).toHaveBeenCalledWith('activityInstances');
  expect(f.activityTree.childActivityInstances).toEqual([]);
  expect(f.activityTree.childTransitionInstances).toEqual([]);
  expect(
    f.fetch.mock.calls.some(([url]) => String(url) === '/engine-rest/process-instance/instance'),
  ).toBe(false);
  expect(f.root().textContent).toContain('Process completed.');
});
