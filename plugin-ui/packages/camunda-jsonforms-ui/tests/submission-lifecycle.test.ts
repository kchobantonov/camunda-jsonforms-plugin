import { afterEach, expect, it, vi } from 'vitest';
import { createController } from '../src/controller.svelte';
const controllers: ReturnType<typeof createController>[] = [];
async function taskFixture() {
  const engine = {
    active: ['a'],
    suspended: false,
    ended: false,
    historyReadable: true,
    submit: async (): Promise<Response> => new Response(null, { status: 204 }),
  };
  const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
    const url = String(input);
    if (init?.method?.toLowerCase() === 'post') return engine.submit();
    if (url.includes('/history/process-instance/'))
      return engine.historyReadable
        ? Response.json({ endTime: '2026-01-01', state: 'COMPLETED' })
        : new Response('{}', { status: 403 });
    if (url.endsWith('/process-instance/instance'))
      return engine.ended
        ? new Response('{}', { status: 404 })
        : Response.json({
            id: 'instance',
            definitionId: 'definition',
            suspended: engine.suspended,
          });
    if (url.includes('/task?'))
      return Response.json(
        engine.active.map((id) => ({ id, formKey: 'form?deployment=forms/' + id })),
      );
    const task = url.match(/\/task\/([^/?]+)(?:\/(.*))?$/);
    if (task) {
      if (!engine.active.includes(task[1])) return new Response('{}', { status: 404 });
      if (task[2] === 'form') return Response.json({ key: 'form?deployment=forms/' + task[1] });
      if (task[2] === 'deployed-form')
        return Response.json({
          [`forms/${task[1]}.schema.json`]: {
            type: 'object',
            properties: { label: { type: 'string' } },
          },
          [`forms/${task[1]}.uischema.json`]: { type: 'Control', scope: '#/properties/label' },
        });
      if (task[2]?.startsWith('form-variables')) return Response.json({});
      return Response.json({
        id: task[1],
        processInstanceId: 'instance',
        suspended: engine.suspended,
      });
    }
    throw new Error('Unexpected request ' + url);
  });
  vi.stubGlobal('fetch', fetch);
  const host = document.createElement('div');
  const controller = createController(host, true);
  controllers.push(controller);
  Object.assign(controller.state.options, { processInstanceId: 'instance', taskWaitTimeout: 0 });
  controller.connect();
  await vi.waitFor(() => expect(controller.state.step?.task?.id).toBe('a'));
  return {
    engine,
    host,
    controller,
    fetch,
    send: () => controller.action({ action: 'camunda:complete' }),
  };
}
afterEach(() => {
  controllers.forEach((controller) => controller.disconnect());
  controllers.length = 0;
  vi.unstubAllGlobals();
});
it.each(['next', 'completed', 'waiting', 'suspended', 'unavailable'])(
  'reconciles an externally changed task to %s without submitting the stale form',
  async (destination) => {
    const f = await taskFixture();
    f.engine.active = destination === 'next' ? ['b'] : [];
    f.engine.ended = ['completed', 'unavailable'].includes(destination);
    f.engine.historyReadable = destination !== 'unavailable';
    f.engine.suspended = destination === 'suspended';
    const accepted = vi.fn();
    f.host.addEventListener('submission-accepted', accepted);
    await f.send();
    expect(f.fetch.mock.calls.filter(([, init]) => init?.method === 'post')).toHaveLength(0);
    expect(accepted).not.toHaveBeenCalled();
    if (destination === 'suspended' || destination === 'unavailable')
      expect(f.controller.state.error?.code).toBe(
        destination === 'suspended' ? 'PROCESS_INSTANCE_SUSPENDED' : 'PROCESS_INSTANCE_UNAVAILABLE',
      );
    else {
      expect(f.controller.state.error).toBeNull();
      expect(f.controller.state.step?.kind).toBe(destination === 'next' ? 'task' : destination);
      if (destination === 'next') expect(f.controller.state.step?.task?.id).toBe('b');
      else expect(f.controller.state.form).toBeNull();
    }
  },
);
it.each([400, 404, 409, 500])(
  'recovers a task completion race returning HTTP %s without replaying the write',
  async (status) => {
    const f = await taskFixture();
    f.engine.submit = async () => {
      f.engine.active = ['b'];
      return Response.json({ message: 'Task changed' }, { status });
    };
    await f.send();
    expect(f.controller.state.step?.task?.id).toBe('b');
    expect(f.controller.state.error).toBeNull();
    expect(f.fetch.mock.calls.filter(([, init]) => init?.method === 'post')).toHaveLength(1);
  },
);
it('keeps a real submission error when reconciliation finds the same task', async () => {
  const f = await taskFixture();
  f.controller.change({ data: { label: 'My draft' } });
  f.engine.submit = async () => Response.json({ message: 'Delegate failed' }, { status: 500 });
  await f.send();
  expect(f.controller.state.error?.message).toContain('Delegate failed');
  expect(f.controller.state.error?.outcome).toBe('unknown');
  expect(f.controller.state.data.label).toBe('My draft');
});
it('makes no requests on focus or visibility changes and recovers stale tasks on action', async () => {
  const f = await taskFixture();
  f.controller.change({ data: { label: 'My draft' } });
  const revision = f.controller.state.revision;
  const initialRequests = f.fetch.mock.calls.length;
  const visibility = vi.spyOn(document, 'visibilityState', 'get');
  try {
    for (const active of [['a'], ['b']]) {
      f.engine.active = active;
      visibility.mockReturnValue('hidden');
      window.dispatchEvent(new Event('blur'));
      document.dispatchEvent(new Event('visibilitychange'));
      visibility.mockReturnValue('visible');
      document.dispatchEvent(new Event('visibilitychange'));
      window.dispatchEvent(new Event('focus'));
      await new Promise((resolve) => setTimeout(resolve, 30));
      expect(f.fetch).toHaveBeenCalledTimes(initialRequests);
      expect(f.controller.state.revision).toBe(revision);
      expect(f.controller.state.step?.task?.id).toBe('a');
      expect(f.controller.state.data.label).toBe('My draft');
    }
  } finally {
    visibility.mockRestore();
  }
  await f.send();
  expect(f.controller.state.step?.task?.id).toBe('b');
  expect(f.controller.state.error).toBeNull();
  expect(f.fetch.mock.calls.filter(([, init]) => init?.method === 'post')).toHaveLength(0);
});
async function fixture(workflow = false, direct = false) {
  let submit: () => Promise<Response> = async () => Response.json({ id: 'instance' });
  const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    if (init?.method?.toLowerCase() === 'post') return submit();
    if (url.endsWith('/process-definition/definition')) return Response.json({ id: 'definition' });
    if (url.endsWith('/startForm'))
      return Response.json({
        key: direct ? '' : 'embedded:app:webjars/forms/jsonforms.html?deployment=forms/Input',
      });
    if (url.endsWith('/deployed-start-form'))
      return Response.json({
        'forms/Input.schema.json': { type: 'object', properties: { label: { type: 'string' } } },
        'forms/Input.uischema.json': { type: 'Control', scope: '#/properties/label' },
      });
    if (url.includes('form-variables')) return Response.json({});
    if (url.endsWith('/process-instance/instance'))
      return Response.json({ id: 'instance', definitionId: 'definition' });
    if (url.includes('/task?')) return Response.json([]);
    throw new Error('Unexpected request ' + url);
  });
  vi.stubGlobal('fetch', fetch);
  const host = document.createElement('div');
  const controller = createController(host, workflow);
  controllers.push(controller);
  Object.assign(controller.state.options, {
    processDefinitionId: 'definition',
    taskWaitTimeout: 0,
    startMode: direct ? 'direct' : 'auto',
  });
  if (!direct) {
    controller.connect();
    await vi.waitFor(() => expect(controller.state.form).not.toBeNull());
  }
  return {
    host,
    controller,
    fetch,
    response: (callback: typeof submit) => {
      submit = callback;
    },
    send: () =>
      controller.action({ action: 'camunda:submit', context: { data: { label: 'Reviewed' } } }),
  };
}
it('accepts a single start once, reports parsed acceptance and requires explicit restart', async () => {
  const f = await fixture();
  const accepted = vi.fn();
  f.host.addEventListener('submission-accepted', accepted);
  await f.send();
  await f.send();
  await f.controller.refresh();
  expect(f.fetch.mock.calls.filter(([, init]) => init?.method === 'post')).toHaveLength(1);
  expect(f.controller.state.startAccepted).toBe(true);
  expect(accepted.mock.calls[0][0].detail.instance.id).toBe('instance');
  await f.controller.restart();
  await f.send();
  expect(f.fetch.mock.calls.filter(([, init]) => init?.method === 'post')).toHaveLength(2);
});
it.each(['network', 'redirect', 'invalid', 'replacement', 'server'])(
  'keeps %s start outcomes blocked, including binding echoes and later suspension',
  async (mode) => {
    const f = await fixture();
    const accepted = vi.fn();
    f.host.addEventListener('submission-accepted', accepted);
    if (mode === 'replacement')
      f.controller.state.options.interceptors = [
        { responseError: () => Response.json({ message: 'Sign in' }, { status: 401 }) },
      ];
    f.response(async () => {
      if (mode === 'network') throw new TypeError('Connection interrupted');
      if (mode === 'invalid') return Response.json({});
      if (mode === 'replacement') return new Response('', { status: 504 });
      if (mode === 'server') return new Response('', { status: 500 });
      const response = Response.json({});
      Object.defineProperty(response, 'redirected', { value: true });
      return response;
    });
    await f.send();
    expect(f.controller.state.error?.outcome).toBe('unknown');
    f.controller.bindInstance('stale-instance');
    await f.controller.refresh();
    await f.send();
    expect(f.fetch.mock.calls.filter(([, init]) => init?.method === 'post')).toHaveLength(1);
    expect(accepted).not.toHaveBeenCalled();
  },
);
it('retains a late accepted start across disconnect and reconnect without sending it twice', async () => {
  const f = await fixture();
  let release!: (response: Response) => void;
  f.response(
    () =>
      new Promise((resolve) => {
        release = resolve;
      }),
  );
  const superseded = vi.fn();
  f.host.addEventListener('instance-superseded', superseded);
  const pending = f.send();
  await vi.waitFor(() => expect(release).toBeTypeOf('function'));
  f.controller.disconnect();
  f.controller.connect();
  release(Response.json({ id: 'instance' }));
  await pending;
  expect(f.controller.state.instanceId).toBe('instance');
  expect(f.controller.state.startAccepted).toBe(true);
  expect(superseded).toHaveBeenCalledTimes(1);
  await f.send();
  expect(f.fetch.mock.calls.filter(([, init]) => init?.method === 'post')).toHaveLength(1);
});
it('never aborts a direct start and retains its id before cancelling next-step reads', async () => {
  const f = await fixture(true, true);
  let release!: (response: Response) => void;
  f.response(
    () =>
      new Promise((resolve) => {
        release = resolve;
      }),
  );
  f.controller.connect();
  await vi.waitFor(() => expect(release).toBeTypeOf('function'));
  const request = f.fetch.mock.calls.find(([, init]) => init?.method === 'POST')!;
  expect(request[1]?.signal).toBeUndefined();
  f.controller.disconnect();
  release(Response.json({ id: 'instance' }));
  await vi.waitFor(() => expect(f.controller.state.instanceId).toBe('instance'));
  f.controller.connect();
  await vi.waitFor(() => expect(f.controller.state.step?.kind).toBe('waiting'));
  expect(f.fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(1);
});
it('waits for host action callbacks and keeps a visible error if they fail', async () => {
  const f = await fixture();
  let release!: () => void;
  const handle = (event: any) => {
    event.detail[0].callback = () =>
      new Promise<void>((resolve) => {
        release = resolve;
      });
  };
  f.host.addEventListener('handle-action', handle);
  const pending = f.controller.action({ action: 'review:confirm' });
  await vi.waitFor(() => expect(release).toBeTypeOf('function'));
  expect(f.controller.state.busy).toBe(true);
  release();
  await pending;
  expect(f.controller.state.busy).toBe(false);
  f.host.removeEventListener('handle-action', handle);
  await f.controller.action({
    action: 'review:confirm',
    callback: () => {
      throw new Error('Host action failed');
    },
  });
  expect(f.controller.state.notice).toContain('Host action failed');
});
it('keeps a known rejection retryable and never sends when a request interceptor refuses', async () => {
  const f = await fixture();
  f.controller.state.options.interceptors = [
    {
      request: () => {
        throw new Error('Session not ready');
      },
    },
  ];
  await f.send();
  expect(f.controller.state.notice).toContain('Session not ready');
  f.controller.state.options.interceptors = [];
  f.response(async () =>
    Response.json(
      {
        message: 'Invalid label',
        validationErrors: [
          {
            keyword: 'required',
            instancePath: '',
            params: { missingProperty: 'label' },
            message: 'Label required',
          },
        ],
      },
      { status: 400 },
    ),
  );
  await f.send();
  expect(f.controller.state.additionalErrors).toHaveLength(1);
  f.response(async () => Response.json({ id: 'instance' }));
  await f.send();
  expect(f.controller.state.startAccepted).toBe(true);
});
it('refuses invalid direct-start variable maps before any write and recovers after correction', async () => {
  const f = await fixture(true, true);
  f.controller.state.options.variables = [] as any;
  f.controller.connect();
  await vi.waitFor(() => expect(f.controller.state.error?.outcome).toBe('not-submitted'));
  expect(f.fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(0);
  f.controller.state.options.variables = {};
  await f.controller.refresh();
  expect(f.controller.state.step?.kind).toBe('waiting');
  expect(f.fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(1);
});
