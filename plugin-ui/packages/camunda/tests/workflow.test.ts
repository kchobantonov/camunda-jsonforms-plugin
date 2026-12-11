import { describe, it, expect, vi } from 'vitest';
import { RestClient } from '../src/core/rest';
import {
  resolveTaskStep,
  resolveWorkflowStart,
  directVariables,
  WorkflowCancelled,
} from '../src/core/workflow';
import { CamundaFormApi } from '../src/core/api';
import { WorkflowError } from '../src/core/lifecycle';
const config = { url: '/engine-rest', processDefinitionKey: 'review', taskWaitTimeout: 0 };
function client(handler: (url: string, init?: RequestInit) => any, signal?: AbortSignal) {
  return {
    options: { signal },
    fetch: vi.fn(async (url: string, init?: RequestInit) => {
      const body = handler(url, init);
      return body instanceof Response ? body : Response.json(body);
    }),
  } as unknown as RestClient;
}
const task = (id: string) => ({
  id,
  formKey: 'embedded:app:webjars/forms/jsonforms.html?deployment=forms/' + id,
  priority: 50,
  created: '2026-01-01',
});
const form = {
  schema: { type: 'object' },
  data: {},
  variables: {},
  translations: {},
  camundaFormConfig: { url: '/engine-rest', taskId: 'a' },
} as any;
describe('workflow resolution', () => {
  it('loads the start form without starting an instance', async () => {
    const load = vi.spyOn(CamundaFormApi.prototype, 'loadForm').mockResolvedValue(form);
    const c = client((url) =>
      url.endsWith('/startForm')
        ? { key: 'form?deployment=start' }
        : { id: 'definition', key: 'review' },
    );
    try {
      expect((await resolveWorkflowStart(c, config)).kind).toBe('start');
      expect(c.fetch).toHaveBeenCalledTimes(2);
    } finally {
      load.mockRestore();
    }
  });
  it('keeps both parallel tasks and honors the preferred task', async () => {
    const load = vi.spyOn(CamundaFormApi.prototype, 'loadForm').mockResolvedValue(form);
    const c = client((url) =>
      url.includes('/process-instance/')
        ? { id: 'instance', definitionId: 'definition' }
        : url.includes('/process-definition/')
          ? { key: 'review' }
          : [task('a'), task('b')],
    );
    try {
      const step = await resolveTaskStep(c, { ...config, taskId: 'b' }, 'instance');
      expect(step.task?.id).toBe('b');
      expect(step.tasks).toHaveLength(2);
      expect(load).toHaveBeenCalledWith(c, { url: config.url, taskId: 'b' });
    } finally {
      load.mockRestore();
    }
  });
  it('detects suspension before querying active tasks or loading forms', async () => {
    const c = client((url) =>
      url.includes('/process-definition/')
        ? { key: 'review' }
        : { id: 'instance', definitionId: 'definition', suspended: true },
    );
    await expect(resolveTaskStep(c, config, 'instance')).rejects.toMatchObject({
      code: 'PROCESS_INSTANCE_SUSPENDED',
    });
    expect(c.fetch).toHaveBeenCalledTimes(2);
  });
  it('re-resolves when a task disappears between the task query and form loading', async () => {
    const load = vi
      .spyOn(CamundaFormApi.prototype, 'loadForm')
      .mockRejectedValueOnce(new WorkflowError('ENGINE_REQUEST_FAILED', 'Task gone', 404))
      .mockResolvedValue(form);
    let queries = 0;
    const c = client((url) =>
      url.includes('/process-instance/')
        ? { id: 'instance', definitionId: 'definition' }
        : url.includes('/process-definition/')
          ? { key: 'review' }
          : [task(++queries === 1 ? 'a' : 'b')],
    );
    try {
      expect((await resolveTaskStep(c, config, 'instance')).task?.id).toBe('b');
      expect(load).toHaveBeenCalledTimes(2);
    } finally {
      load.mockRestore();
    }
  });
  it('re-resolves when a task disappears while looking up its form key', async () => {
    const load = vi.spyOn(CamundaFormApi.prototype, 'loadForm').mockResolvedValue(form);
    let queries = 0;
    const c = client((url) => {
      if (url.endsWith('/task/a/form')) return new Response('{}', { status: 404 });
      if (url.includes('/process-instance/')) return { id: 'instance', definitionId: 'definition' };
      if (url.includes('/process-definition/')) return { key: 'review' };
      return ++queries === 1 ? [{ id: 'a' }] : [task('b')];
    });
    try {
      expect((await resolveTaskStep(c, config, 'instance')).task?.id).toBe('b');
      expect(queries).toBe(2);
      expect(load).toHaveBeenCalledExactlyOnceWith(c, { url: config.url, taskId: 'b' });
    } finally {
      load.mockRestore();
    }
  });
  it('bounds retries when form loading keeps returning 404', async () => {
    const load = vi
      .spyOn(CamundaFormApi.prototype, 'loadForm')
      .mockRejectedValue(new WorkflowError('ENGINE_REQUEST_FAILED', 'Resource missing', 404));
    const c = client((url) =>
      url.includes('/process-instance/')
        ? { id: 'instance', definitionId: 'definition' }
        : url.includes('/process-definition/')
          ? { key: 'review' }
          : [task('a')],
    );
    try {
      await expect(resolveTaskStep(c, config, 'instance')).rejects.toMatchObject({ status: 404 });
      expect(load).toHaveBeenCalledTimes(3);
    } finally {
      load.mockRestore();
    }
  });
  it('rejects another process on every resolution before loading its form', async () => {
    const c = client((url) =>
      url.includes('/process-definition/')
        ? { key: 'other' }
        : { id: 'instance', definitionId: 'other-definition' },
    );
    for (let retry = 0; retry < 2; retry++)
      await expect(resolveTaskStep(c, config, 'instance')).rejects.toMatchObject({
        code: 'PROCESS_INSTANCE_NOT_OF_DEFINITION',
      });
    expect(c.fetch).toHaveBeenCalledTimes(4);
  });
  it('treats absent runtime and unreadable history as unavailable, not complete', async () => {
    const c = client(() => new Response('{}', { status: 404 }));
    await expect(resolveTaskStep(c, config, 'unknown')).rejects.toMatchObject({
      code: 'PROCESS_INSTANCE_UNAVAILABLE',
    });
  });
  it('reports completion with readable ended history', async () => {
    const c = client((url) =>
      url.includes('/history/')
        ? { endTime: '2026-01-01', state: 'COMPLETED' }
        : new Response('{}', { status: 404 }),
    );
    expect(await resolveTaskStep(c, config, 'ended')).toMatchObject({
      kind: 'completed',
      state: 'COMPLETED',
    });
  });
  it('returns waiting for active asynchronous work without tasks', async () => {
    const c = client((url) =>
      url.includes('/process-instance/')
        ? { id: 'instance', definitionId: 'definition' }
        : url.includes('/process-definition/')
          ? { key: 'review' }
          : [],
    );
    expect(await resolveTaskStep(c, config, 'instance')).toMatchObject({ kind: 'waiting' });
  });
  it('cancels a superseded resolution', async () => {
    const abort = new AbortController();
    abort.abort();
    await expect(
      resolveTaskStep(
        client(() => ({}), abort.signal),
        config,
        'instance',
      ),
    ).rejects.toBeInstanceOf(WorkflowCancelled);
  });
  it('uses REST descriptors for direct variables', () =>
    expect(
      directVariables({ name: 'Ada', profile: { age: 20 }, nil: null, unset: undefined }),
    ).toEqual({
      name: { value: 'Ada' },
      profile: { type: 'Json', value: '{"age":20}' },
      nil: { type: 'Null', value: null },
    }));
  it('does not treat arbitrary HTTP failures as suspension', async () => {
    const c = client(() => new Response('{"message":"unexpected"}', { status: 500 }));
    await expect(resolveTaskStep(c, config, 'instance')).rejects.toBeInstanceOf(WorkflowError);
    await expect(resolveTaskStep(c, config, 'instance')).rejects.toMatchObject({
      code: 'ENGINE_REQUEST_FAILED',
    });
  });
});
