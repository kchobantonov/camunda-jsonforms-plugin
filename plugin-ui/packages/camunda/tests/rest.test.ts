import { afterEach, expect, it, vi } from 'vitest';
import { RestClient } from '../src/core/rest';
afterEach(() => vi.unstubAllGlobals());
it('applies locale, host auth and cancellation to requests and clones response events', async () => {
  const fetch = vi.fn(async () => Response.json({ ok: true }));
  vi.stubGlobal('fetch', fetch);
  const abort = new AbortController();
  const emit = vi.fn();
  const client = new RestClient(
    [
      {
        request: (input, init) => {
          new Headers(init?.headers).forEach(() => {});
          const headers = new Headers(init?.headers);
          headers.set('Authorization', 'Bearer host');
          return [input, { ...init, headers }];
        },
      },
    ],
    { locale: 'bg', signal: abort.signal, emit },
  );
  const response = await client.fetch('/engine-rest/task');
  const init = fetch.mock.calls[0][1] as RequestInit;
  expect(new Headers(init.headers).get('Accept-Language')).toBe('bg');
  expect(new Headers(init.headers).get('Authorization')).toBe('Bearer host');
  expect(init.signal).toBe(abort.signal);
  expect(await response.json()).toEqual({ ok: true });
  expect(await emit.mock.calls[1][1].json()).toEqual({ ok: true });
});
it('leaves error emission to the load/action boundary', async () => {
  const error = new TypeError('offline');
  vi.stubGlobal('fetch', () => Promise.reject(error));
  const emit = vi.fn();
  await expect(new RestClient([], { emit }).fetch('/engine-rest/task')).rejects.toBe(error);
  expect(emit.mock.calls.map((call) => call[0])).toEqual(['load-request']);
});

it('notifies HTTP auth hooks once and preserves the response body for the form API', async () => {
  const payload = { message: 'Sign in' };
  vi.stubGlobal('fetch', async () => Response.json(payload, { status: 401 }));
  const responseError = vi.fn((error) => error);
  const response = await new RestClient([{ responseError }]).fetch('/engine-rest/task');
  expect(responseError).toHaveBeenCalledTimes(1);
  expect(responseError.mock.calls[0][0].response.status).toBe(401);
  expect(await response.json()).toEqual(payload);
});

import { writeOutcome, type WriteProgress } from '../src/core/rest';
it('retains original response provenance when an interceptor replaces a refusal', async () => {
  const original = new Response('', { status: 504 });
  vi.stubGlobal('fetch', async () => original);
  const progress: WriteProgress = {};
  const response = await new RestClient([
    { responseError: () => new Response('', { status: 401 }) },
  ]).fetch('/submit', { method: 'POST' }, progress);
  expect(progress.answer).toBe(original);
  expect(response.status).toBe(401);
  expect(writeOutcome(progress)).toBe('unknown');
});
it.each([400, 401, 403, 500, 501, 502, 504])(
  'classifies unchanged status %s conservatively',
  async (status) => {
    vi.stubGlobal('fetch', async () => new Response('', { status }));
    const progress: WriteProgress = {};
    await new RestClient().fetch('/submit', { method: 'POST' }, progress);
    expect(writeOutcome(progress)).toBe(status < 500 ? 'rejected' : 'unknown');
  },
);
