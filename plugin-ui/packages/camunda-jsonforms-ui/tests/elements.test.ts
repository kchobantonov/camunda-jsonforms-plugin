import { afterEach, expect, it, vi } from 'vitest';
import { page, userEvent } from 'vitest/browser';
import { registerFormElement, registerWorkflowElement } from '../src/define';
afterEach(() => {
  document.body.replaceChildren();
  vi.unstubAllGlobals();
});
it('renders current shadcn controls in isolated single-form elements', async () => {
  registerFormElement();
  const first = document.createElement('camunda-jsonforms-form');
  const second = document.createElement('camunda-jsonforms-form');
  for (const element of [first, second]) {
    element.schema = { type: 'object', properties: { name: { type: 'string' } } };
    element.uischema = { type: 'Control', scope: '#/properties/name' };
  }
  first.locale = 'bg';
  first.mode = 'dark';
  first.data = { name: 'First' };
  second.data = { name: 'Second' };
  document.body.append(first, second);
  await vi.waitFor(() => expect(first.shadowRoot?.querySelector('input')?.value).toBe('First'));
  expect(second.shadowRoot?.querySelector('input')?.value).toBe('Second');
  expect(second.locale).toBe('en');
  expect(first.shadowRoot?.querySelector('[data-mode="dark"]')).toBeTruthy();
});
it('dispatches the legacy array event contract through the shadow boundary', async () => {
  registerFormElement();
  const form = document.createElement('camunda-jsonforms-form');
  const change = vi.fn();
  document.body.addEventListener('change', change, { once: true });
  form.schema = { type: 'object', properties: { name: { type: 'string' } } };
  form.data = { name: 'Ada' };
  document.body.append(form);
  await vi.waitFor(() => expect(change).toHaveBeenCalled());
  const event = change.mock.calls[0][0] as CustomEvent;
  expect(Array.isArray(event.detail)).toBe(true);
  expect(event.bubbles).toBe(true);
  expect(event.composed).toBe(true);
});
it('shows a suspended workflow error model and refreshes without starting again', async () => {
  registerWorkflowElement();
  let suspended = true;
  const fetch = vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input);
    if (url.endsWith('/process-instance/instance'))
      return Response.json({ id: 'instance', definitionId: 'definition', suspended });
    if (url.includes('/task?')) return Response.json([]);
    throw new Error('Unexpected request ' + url);
  });
  vi.stubGlobal('fetch', fetch);
  const form = document.createElement('camunda-jsonforms-workflow');
  form.processInstanceId = 'instance';
  form.taskWaitTimeout = 0;
  form.errorUimodel = {
    uischema: {
      type: 'VerticalLayout',
      elements: [
        { type: 'Label', text: 'Paused for maintenance' },
        { type: 'Button', label: 'Check again', action: 'workflow:refresh' },
      ],
    },
  };
  document.body.append(form);
  await vi.waitFor(() => expect(form.shadowRoot?.textContent).toContain('Paused for maintenance'));
  suspended = false;
  const button = [...form.shadowRoot!.querySelectorAll('button')].find((button) =>
    button.textContent?.includes('Check again'),
  )!;
  button.click();
  await vi.waitFor(() =>
    expect(form.shadowRoot?.textContent).toContain('Waiting for the next task'),
  );
  expect(fetch.mock.calls.every((call) => !String(call[0]).endsWith('/start'))).toBe(true);
});
it('uses fixed tags and keeps registration idempotent', () => {
  expect(registerFormElement()).toBe(customElements.get('camunda-jsonforms-form'));
  expect(registerFormElement()).toBe(registerFormElement());
  expect(registerWorkflowElement()).toBe(customElements.get('camunda-jsonforms-workflow'));
});
it('keeps the submitted form until parallel task resources load and follows both branches', async () => {
  registerWorkflowElement();
  let started = false;
  let ended = false;
  let active = ['a', 'b'];
  let release: (value: Response) => void = () => {};
  let hold = true;
  const schema = {
    type: 'object',
    properties: { name: { type: 'string', minLength: 3 } },
    required: ['name'],
  };
  const ui = (name: string) => ({
    type: 'VerticalLayout',
    elements: [
      { type: 'Control', scope: '#/properties/name' },
      { type: 'Button', label: name, action: 'camunda:submit' },
    ],
  });
  function resources(name: string) {
    return {
      [`forms/${name}.schema.json`]: schema,
      [`forms/${name}.uischema.json`]: ui(name === 'start' ? 'Start request' : 'Complete ' + name),
    };
  }
  const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
    const url = String(input);
    if (init?.method?.toLowerCase() === 'post') {
      if (url.endsWith('/process-definition/definition/submit-form')) {
        started = true;
        return Response.json({ id: 'instance' });
      }
      const id = url.match(/\/task\/([^/]+)\/submit-form/)?.[1];
      if (id) {
        active = active.filter((task) => task !== id);
        if (!active.length) ended = true;
        return new Response(null, { status: 204 });
      }
    }
    if (url.includes('/history/process-instance/'))
      return Response.json({ endTime: ended ? '2026-01-01' : null, state: 'COMPLETED' });
    if (url.endsWith('/process-instance/instance'))
      return ended
        ? new Response('{}', { status: 404 })
        : Response.json({ id: 'instance', definitionId: 'definition' });
    if (url.includes('/task?'))
      return Response.json(
        active.map((id) => ({ id, name: 'Task ' + id, formKey: 'form?deployment=forms/' + id })),
      );
    if (url.endsWith('/deployed-start-form')) return Response.json(resources('start'));
    if (url.endsWith('/form-variables') || url.includes('/form-variables?'))
      return Response.json({});
    const task = url.match(/\/task\/([^/?]+)(?:\/(form|deployed-form))?$/);
    if (task) {
      if (task[2] === 'form') return Response.json({ key: 'form?deployment=forms/' + task[1] });
      if (task[2] === 'deployed-form') {
        if (hold && task[1] === 'a')
          return new Promise((resolve) => {
            release = resolve;
          });
        return Response.json(resources(task[1]));
      }
      return Response.json({ id: task[1], processInstanceId: 'instance' });
    }
    if (url.endsWith('/startForm')) return Response.json({ key: 'form?deployment=forms/start' });
    if (url.includes('/process-definition/'))
      return Response.json({ id: 'definition', key: 'review' });
    throw new Error('Unexpected request ' + url);
  });
  vi.stubGlobal('fetch', fetch);
  const form = document.createElement('camunda-jsonforms-workflow');
  form.processDefinitionKey = 'review';
  document.body.append(form);
  await vi.waitFor(() => expect(form.shadowRoot?.textContent).toContain('Start request'));
  expect(started).toBe(false);
  const edit = () => page.getByRole('textbox').fill('Valid request');
  await edit();
  await page.getByRole('button', { name: 'Start request', exact: true }).click();
  await vi.waitFor(() => expect(started).toBe(true));
  await vi.waitFor(() =>
    expect(fetch.mock.calls.some((call) => String(call[0]).endsWith('/task/a/deployed-form'))).toBe(
      true,
    ),
  );
  expect(form.shadowRoot!.textContent).toContain('Start request');
  expect(form.shadowRoot!.textContent).toContain('Submitting');
  hold = false;
  release(Response.json(resources('a')));
  await vi.waitFor(() => expect(form.shadowRoot!.textContent).toContain('Complete a'));
  expect(form.shadowRoot!.querySelectorAll('[role="tab"]')).toHaveLength(2);
  const selected = () => form.shadowRoot!.querySelector('[role="tab"][aria-selected="true"]')!;
  expect(selected().textContent).toContain('Task a');
  const panel = form.shadowRoot!.getElementById(selected().getAttribute('aria-controls')!);
  expect(panel?.getAttribute('role')).toBe('tabpanel');
  expect(panel?.getAttribute('aria-labelledby')).toBe(selected().id);
  await edit();
  (selected() as HTMLElement).focus();
  await userEvent.keyboard('{ArrowRight}');
  await vi.waitFor(() => expect(form.shadowRoot!.textContent).toContain('Complete b'));
  await page.getByRole('textbox').fill('Draft for branch B');
  expect(selected().textContent).toContain('Task b');
  await page.getByRole('tab', { name: 'Task a', exact: true }).click();
  await vi.waitFor(() => expect(form.shadowRoot!.textContent).toContain('Complete a'));
  expect(form.shadowRoot!.querySelector('input')!.value).toBe('Valid request');
  const complete = () =>
    [...form.shadowRoot!.querySelectorAll('button')]
      .find((button) => button.textContent?.includes('Complete'))!
      .click();
  await edit();
  complete();
  await vi.waitFor(() => expect(form.shadowRoot!.textContent).toContain('Complete b'));
  expect(active).toEqual(['b']);
  await edit();
  complete();
  await vi.waitFor(() => expect(form.shadowRoot!.textContent).toContain('Process completed'));
  expect(
    fetch.mock.calls.filter((call) =>
      String(call[0]).endsWith('/process-definition/definition/submit-form'),
    ),
  ).toHaveLength(1);
});

it('does not retry an uncertain direct start when its response has no instance id', async () => {
  registerWorkflowElement();
  const fetch = vi.fn(async (_input: RequestInfo | URL, init?: RequestInit) =>
    Response.json(init?.method === 'POST' ? {} : { id: 'definition', key: 'review' }),
  );
  vi.stubGlobal('fetch', fetch);
  const error = vi.fn();
  const form = document.createElement('camunda-jsonforms-workflow');
  form.startMode = 'direct';
  form.processDefinitionKey = 'review';
  form.addEventListener('workflow-error', error);
  document.body.append(form);
  await vi.waitFor(() => expect(error).toHaveBeenCalled());
  await form.refresh();
  expect(fetch.mock.calls.filter((call) => call[1]?.method === 'POST')).toHaveLength(1);
  expect(form.shadowRoot?.textContent).toContain('did not return a process instance id');
  expect(form.shadowRoot?.querySelector('button')).toBeNull();
});

it("retains usable control sizing under Camunda's 10px document root", async () => {
  const original = document.documentElement.style.fontSize;
  document.documentElement.style.fontSize = '10px';
  try {
    registerFormElement();
    const form = document.createElement('camunda-jsonforms-form');
    form.schema = { type: 'object', properties: { name: { type: 'string' } } };
    document.body.append(form);
    await vi.waitFor(() => expect(form.shadowRoot?.querySelector('input')).toBeTruthy());
    const input = form.shadowRoot!.querySelector('input')!;
    expect(parseFloat(getComputedStyle(input).fontSize)).toBeGreaterThanOrEqual(14);
    expect(input.getBoundingClientRect().height).toBeGreaterThanOrEqual(30);
  } finally {
    document.documentElement.style.fontSize = original;
  }
});

it('blocks refresh and restart while a direct start is still in flight', async () => {
  registerWorkflowElement();
  let finish: (response: Response) => void = () => {};
  const fetch = vi.fn(async (_input: RequestInfo | URL, init?: RequestInit): Promise<Response> =>
    init?.method === 'POST'
      ? new Promise((resolve) => {
          finish = resolve;
        })
      : Response.json({ id: 'definition', key: 'review' }),
  );
  vi.stubGlobal('fetch', fetch);
  const form = document.createElement('camunda-jsonforms-workflow');
  form.processDefinitionKey = 'review';
  form.startMode = 'direct';
  document.body.append(form);
  await vi.waitFor(() =>
    expect(fetch.mock.calls.some((call) => call[1]?.method === 'POST')).toBe(true),
  );
  await form.refresh();
  await form.restart();
  expect(fetch.mock.calls.filter((call) => call[1]?.method === 'POST')).toHaveLength(1);
  finish(Response.json({}));
  await vi.waitFor(() =>
    expect(form.shadowRoot?.textContent).toContain('did not return a process instance id'),
  );
});

it('accepts external context and host errors without crossing element boundaries', async () => {
  registerFormElement();
  const form = document.createElement('camunda-jsonforms-form');
  form.setAttribute('external', '{"help":"Host context"}');
  form.setAttribute('renderer-settings', '{"trim":true}');
  form.schema = { type: 'object', properties: { label: { type: 'string' } } };
  form.uischema = { type: 'Control', scope: '#/properties/label' };
  form.data = { label: 'value' };
  form.additionalErrors = [
    {
      keyword: 'custom',
      instancePath: '/label',
      schemaPath: '',
      params: {},
      message: 'Host rejected this value',
    },
  ];
  document.body.append(form);
  await vi.waitFor(() =>
    expect(form.shadowRoot?.textContent).toContain('Host rejected this value'),
  );
  expect(form.external).toEqual({ help: 'Host context' });
  expect(form.rendererSettings).toEqual({ trim: true });
  form.additionalErrors = [];
  await vi.waitFor(() =>
    expect(form.shadowRoot?.textContent).not.toContain('Host rejected this value'),
  );
});

it('uses a shared schema discriminator to switch buttons and submit current data to each action', async () => {
  registerFormElement();
  const schema = {
    type: 'object',
    properties: {
      intent: { type: 'string', enum: ['complete', 'escalate'] },
      reason: { type: 'string', minLength: 5 },
    },
    required: ['intent'],
    additionalProperties: false,
    if: { properties: { intent: { const: 'escalate' } } },
    // oxlint-disable-next-line unicorn/no-thenable -- Standard JSON Schema conditional keyword.
    then: { required: ['reason'] },
  };
  const show = (intent: string) => ({
    effect: 'SHOW',
    condition: {
      scope: '#/properties/intent',
      schema: { const: intent },
      failWhenUndefined: true,
    },
  });
  const uischema = {
    type: 'VerticalLayout',
    elements: [
      { type: 'Control', scope: '#/properties/intent' },
      { type: 'Control', scope: '#/properties/reason', rule: show('escalate') },
      {
        type: 'Button',
        label: 'Complete task',
        action: 'camunda:complete',
        rule: show('complete'),
      },
      {
        type: 'Button',
        label: 'Escalate task',
        action: 'camunda:escalation',
        params: { escalationCode: 'REVIEW' },
        rule: show('escalate'),
      },
    ],
  };
  const requests: { url: string; body: any }[] = [];
  const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    if (init?.method?.toLowerCase() === 'post') {
      requests.push({ url, body: JSON.parse(init.body as string) });
      return new Response(null, { status: 204 });
    }
    if (url.endsWith('/deployed-form'))
      return Response.json({
        'forms/Shared.schema.json': schema,
        'forms/Shared.uischema.json': uischema,
      });
    if (url.includes('/form-variables'))
      return Response.json({ intent: { type: 'String', value: 'complete' } });
    if (url.endsWith('/form')) return Response.json({ key: 'form?deployment=forms/Shared' });
    if (url.endsWith('/task/review')) return Response.json({ id: 'review', suspended: false });
    throw new Error('Unexpected request ' + url);
  });
  vi.stubGlobal('fetch', fetch);
  const form = document.createElement('camunda-jsonforms-form');
  form.taskId = 'review';
  document.body.append(form);
  await vi.waitFor(() => expect(form.shadowRoot?.textContent).toContain('Complete task'));
  expect(form.shadowRoot?.textContent).not.toContain('Escalate task');
  await page.getByRole('button', { name: 'Complete task', exact: true }).click();
  await vi.waitFor(() => expect(requests).toHaveLength(1));
  expect(requests[0].url).toMatch(/\/task\/review\/complete$/);
  expect(requests[0].body.variables.intent.value).toBe('complete');
  await page.getByRole('combobox').click();
  await page.getByRole('option', { name: 'escalate', exact: true }).click();
  await vi.waitFor(() => expect(form.shadowRoot?.textContent).toContain('Escalate task'));
  expect(form.shadowRoot?.textContent).not.toContain('Complete task');
  await page.getByRole('textbox').fill('Additional review required');
  await page.getByRole('button', { name: 'Escalate task', exact: true }).click();
  await vi.waitFor(() => expect(requests).toHaveLength(2));
  expect(requests[1].url).toMatch(/\/task\/review\/bpmnEscalation$/);
  expect(requests[1].body.escalationCode).toBe('REVIEW');
  expect(requests[1].body.variables.intent.value).toBe('escalate');
  expect(requests[1].body.variables.reason.value).toBe('Additional review required');
});
it('invokes an awaited host callback exactly once through the real renderer', async () => {
  registerFormElement();
  const form = document.createElement('camunda-jsonforms-form');
  form.schema = { type: 'object', properties: {} };
  form.uischema = { type: 'Button', label: 'Confirm review', action: 'review:confirm' };
  let release!: () => void;
  const callback = vi.fn(
    () =>
      new Promise<void>((resolve) => {
        release = resolve;
      }),
  );
  form.addEventListener('handle-action', (event: any) => {
    event.detail[0].callback = callback;
  });
  document.body.append(form);
  await vi.waitFor(() => expect(form.shadowRoot?.querySelector('button')).toBeTruthy());
  form.shadowRoot!.querySelector('button')!.click();
  await vi.waitFor(() => expect(callback).toHaveBeenCalledTimes(1));
  const button = form.shadowRoot!.querySelector('button')!;
  expect(button.disabled).toBe(true);
  expect(button.getAttribute('aria-busy')).toBe('true');
  expect(button.querySelector('svg[data-icon="inline-start"]')).toBeTruthy();
  const status = form.shadowRoot!.querySelector('[role="status"]');
  expect(status?.textContent).toContain('Submitting');
  expect(status?.classList.contains('sr-only')).toBe(true);
  release();
  await vi.waitFor(() => expect(form.shadowRoot?.textContent).not.toContain('Submitting…'));
  expect(button.querySelector('svg[data-icon="inline-start"]')).toBeNull();
  expect(callback).toHaveBeenCalledTimes(1);
});
it('blocks invalid variables attributes until removal, even when the previous value was absent', async () => {
  registerWorkflowElement();
  const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    if (init?.method === 'POST') return Response.json({ id: 'instance' });
    if (url.endsWith('/process-definition/definition')) return Response.json({ id: 'definition' });
    if (url.endsWith('/process-instance/instance'))
      return Response.json({ id: 'instance', definitionId: 'definition' });
    if (url.includes('/task?')) return Response.json([]);
    throw new Error('Unexpected request ' + url);
  });
  vi.stubGlobal('fetch', fetch);
  const form = document.createElement('camunda-jsonforms-workflow');
  form.processDefinitionId = 'definition';
  form.startMode = 'direct';
  form.taskWaitTimeout = 0;
  form.setAttribute('variables', '{invalid');
  document.body.append(form);
  await vi.waitFor(() => expect(form.shadowRoot?.querySelector('[role="alert"]')).toBeTruthy());
  expect(fetch).not.toHaveBeenCalled();
  form.removeAttribute('variables');
  await vi.waitFor(() =>
    expect(form.shadowRoot?.textContent).toContain('Waiting for the next task'),
  );
  expect(fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(1);
});

it('dismisses a workflow notice without changing the form or making requests', async () => {
  registerFormElement();
  const fetch = vi.fn();
  vi.stubGlobal('fetch', fetch);
  const form = document.createElement('camunda-jsonforms-form');
  form.schema = { type: 'object', properties: {} };
  form.uischema = { type: 'Button', label: 'Check notice', action: 'review:check' };
  form.addEventListener('handle-action', (event: any) => {
    event.detail[0].callback = () => {
      throw new Error('This task was updated elsewhere.');
    };
  });
  document.body.append(form);
  await page.getByRole('button', { name: 'Check notice', exact: true }).click();
  await expect
    .element(page.getByRole('button', { name: 'Dismiss notification', exact: true }))
    .toBeVisible();
  expect(form.shadowRoot?.querySelector('[data-slot="alert"]')?.textContent).toContain(
    'updated elsewhere',
  );
  await page.getByRole('button', { name: 'Dismiss notification', exact: true }).click();
  expect(form.shadowRoot?.querySelector('[data-slot="alert"]')).toBeNull();
  expect(form.shadowRoot?.querySelector('button')?.textContent).toContain('Check notice');
  expect(fetch).not.toHaveBeenCalled();
});
